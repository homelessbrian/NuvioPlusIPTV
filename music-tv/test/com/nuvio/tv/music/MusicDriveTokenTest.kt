package com.nuvio.tv.music

import android.app.Application
import android.content.Context
import android.net.Uri
import com.music.bitchord.data.model.Song
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.util.withAppLocale
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = Application::class)
class MusicDriveTokenTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val prefs by lazy { app.getSharedPreferences("drive-token-test", Context.MODE_PRIVATE) }
    private val context = mockk<Context>()
    private val runtime = mockk<MusicRuntime>()

    /** The Authorization header of each upload that was started. */
    private val uploads = Collections.synchronizedList(mutableListOf<String>())
    private var tokenRequests = 0
    private var revokedAfter = Int.MAX_VALUE

    @Before fun setUp() {
        every { context.applicationContext } returns context
        every { context.getString(any()) } answers { "string ${firstArg<Int>()}" }
        every { context.getString(any(), *anyVararg()) } answers { "string ${firstArg<Int>()}" }
        mockkStatic("com.nuvio.tv.core.util.AppLocaleContextKt")
        every { any<Context>().withAppLocale() } returns context

        val songs = (1..3).map { number ->
            val file = File.createTempFile("song$number", ".mp3").apply { writeText("audio") }
            Song("id$number", "Song $number", "Artist", null,
                localUri = Uri.fromFile(file).toString(), localPath = file.absolutePath)
        }
        val local = mockk<LocalMusicRepositoryStore>()
        every { local.tracks } returns MutableStateFlow(songs)
        val downloads = mockk<MusicDownloadsStore>()
        coEvery { downloads.uploadableFiles() } returns emptyList()
        val secure = mockk<MusicSecurePreferencesStore>()
        every { secure.open(any(), any()) } returns prefs
        every { runtime.job } returns SupervisorJob()
        every { runtime.localMusicRepository } returns local
        every { runtime.musicDownloads } returns downloads
        every { runtime.musicSecurePreferences } returns secure
        mockkObject(MusicRuntime.Companion)
        every { MusicRuntime.current } returns runtime

        prefs.edit().clear()
            .putString("client_id", BuildConfig.GOOGLE_DRIVE_CLIENT_ID)
            .putString("refresh_token", "test-refresh")
            .putString("folder_id", "folder")
            .commit()
    }

    @After fun tearDown() = unmockkAll()

    @Test fun everySongUploadsWithACurrentToken() {
        val state = upload()

        // Every token here is already due for renewal. The first one is used to open the folder.
        assertEquals(listOf("Bearer token2", "Bearer token3", "Bearer token4"), uploads.toList())
        assertEquals(3, state.uploaded)
    }

    @Test fun removedAccessStopsTheUpload() {
        revokedAfter = 2

        val state = upload()

        assertEquals(1, uploads.size)
        assertFalse(state.connected)
        assertEquals("string ${com.nuvio.tv.R.string.music_drive_removed}", state.message)
    }

    private fun upload(): MusicDriveState = runBlocking {
        val store = MusicDriveUploaderStore(runtime)
        MusicDriveUploaderStore::class.java.getDeclaredField("http")
            .apply { isAccessible = true }
            .set(store, fakeGoogle())
        store.uploadAll(context)
        withTimeout(20_000) { store.state.first { !it.busy && it.message != null } }
    }

    private fun fakeGoogle() = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        var code = 200
        var body = """{"id":"file"}"""
        var location: String? = null
        when {
            request.url.encodedPath == "/token" -> {
                tokenRequests++
                if (tokenRequests > revokedAfter) {
                    code = 400
                    body = """{"error":"invalid_grant"}"""
                } else {
                    body = """{"access_token":"token$tokenRequests","expires_in":0}"""
                }
            }
            request.url.queryParameter("uploadType") == "resumable" -> {
                uploads += request.header("Authorization").orEmpty()
                location = "https://upload.invalid/session"
            }
        }
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("fake")
            .apply { if (location != null) header("Location", location) }
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }.build()
}
