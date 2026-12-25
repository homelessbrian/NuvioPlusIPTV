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
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = Application::class)
class MusicDriveFolderTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val prefs by lazy { app.getSharedPreferences("drive-folder-test", Context.MODE_PRIVATE) }
    private val context = mockk<Context>()
    private val runtime = mockk<MusicRuntime>()
    private lateinit var uploadedKey: String

    private var folderStatus = 200
    private var foldersCreated = 0
    private var uploads = 0

    @Before fun setUp() {
        every { context.applicationContext } returns context
        every { context.getString(any()) } answers { "string ${firstArg<Int>()}" }
        every { context.getString(any(), *anyVararg()) } answers { "string ${firstArg<Int>()}" }
        mockkStatic("com.nuvio.tv.core.util.AppLocaleContextKt")
        every { any<Context>().withAppLocale() } returns context

        val songs = (1..1).map { number ->
            val file = File.createTempFile("song$number", ".mp3").apply { writeText("audio") }
            Song("id$number", "Song $number", "Artist", null,
                localUri = Uri.fromFile(file).toString(), localPath = file.absolutePath)
        }
        uploadedKey = songs.single().localUri!!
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
        prefs.edit().putString("uploaded", JSONObject().put(uploadedKey, "old-file").toString()).commit()
    }

    @After fun tearDown() = unmockkAll()

    @Test fun missingFolderIsMadeAgainAndItsSongsUploadedAgain() {
        folderStatus = 404

        upload()

        assertEquals(1, foldersCreated)
        assertEquals(1, uploads)
        assertEquals("new-folder", prefs.getString("folder_id", null))
    }

    @Test fun existingFolderIsKept() {
        upload()

        assertEquals(0, foldersCreated)
        assertEquals(0, uploads)
        assertEquals("folder", prefs.getString("folder_id", null))
    }

    @Test fun otherErrorsDoNotReplaceTheFolder() {
        folderStatus = 500

        upload()

        assertEquals(0, foldersCreated)
        assertEquals(0, uploads)
        assertEquals("folder", prefs.getString("folder_id", null))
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
            request.url.encodedPath == "/token" -> body = """{"access_token":"token","expires_in":3600}"""
            request.url.encodedPath == "/drive/v3/files/folder" -> code = folderStatus
            request.url.encodedPath == "/drive/v3/files" -> {
                foldersCreated++
                body = """{"id":"new-folder"}"""
            }
            request.url.queryParameter("uploadType") == "resumable" -> {
                uploads++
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
