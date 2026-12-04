package com.nuvio.tv.settings.sharing
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SharingScopedStoreTest {
 private class Memory(initial:Preferences=emptyPreferences()):DataStore<Preferences> {
  val value=MutableStateFlow(initial);private val lock=Mutex()
  override val data:Flow<Preferences> = value
  override suspend fun updateData(transform:suspend (Preferences)->Preferences)=lock.withLock {transform(value.value).also {value.value=it}}
 }
 @AfterTest fun reset() {SharingPolicy.install(null) {true}}
 @Test fun firstProfileCanLeaveSharedSettingsWithoutChangingTheOtherProfiles()=runTest {
  val field=SharingCatalog.fields.first {it.owner=="profile:theme_settings" && it.key=="selected_theme"}
  val key=stringPreferencesKey(field.key)
  val one=Memory(preferencesOf(key to "dark"));val two=Memory(preferencesOf(key to "light"));val shared=Memory(preferencesOf(key to "blue"));val lock=Mutex()
  val rules=SharingRules().withScope(field,1,SharingScope.ALL_PROFILES)
  SharingPolicy.install(rules.encode()) {true}
  val first=SharingScopedStore(one,{shared},1,field.owner,lock);val second=SharingScopedStore(two,{shared},2,field.owner,lock)
  assertEquals("blue",first.data.first()[key]);assertEquals("blue",second.data.first()[key])
  first.edit {it[key]="red"}
  assertEquals("red",shared.value.value[key]);assertEquals("dark",one.value.value[key])
  one.edit {it[key]="red"}
  SharingPolicy.install(rules.withScope(field,1,SharingScope.THIS_PROFILE).encode()) {true}
  first.edit {it[key]="green"}
  assertEquals("green",first.data.first()[key]);assertEquals("red",second.data.first()[key]);assertEquals("red",shared.value.value[key])
 }
 @Test fun unconfiguredStoresDoNotOpenASharedFile()=runTest {
  SharingPolicy.install(null) {true}
  var sharedReads=0;val key=stringPreferencesKey("selected_theme");val own=Memory(preferencesOf(key to "dark"))
  val store=SharingScopedStore(own,{sharedReads++;Memory()},2,"profile:theme_settings",Mutex())
  assertEquals("dark",store.data.first()[key]);store.edit {it[key]="light"};assertEquals("light",own.value.value[key]);assertEquals(0,sharedReads)
 }
 @Test fun liveProfileSwitchReprojectsExistingDataWithoutAnotherPreferenceWrite()=runTest {
  val f=SharingCatalog.fields.first {it.owner=="live" && it.key=="show_channel_names"};val root=booleanPreferencesKey(f.key)
  val rules=SharingRules().withScope(f,1,SharingScope.THIS_PROFILE).withScope(f,2,SharingScope.THIS_PROFILE)
  SharingPolicy.install(rules.encode()) {true}
  val raw=Memory(preferencesOf(root to true,booleanPreferencesKey(f.key+"_p1") to false,booleanPreferencesKey(f.key+"_p2") to true))
  val profile=MutableStateFlow(1);val store=SharingLiveStore(raw,profile);val seen=mutableListOf<Boolean?>()
  backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {store.data.collect {seen+=it[root]}}
  runCurrent();assertEquals(listOf<Boolean?>(false),seen)
  profile.value=2;runCurrent();assertEquals(listOf<Boolean?>(false,true),seen)
 }
 @Test fun liveEditsKeepTheLegacyValueAndUnselectedFields()=runTest {
  val f=SharingCatalog.fields.first {it.owner=="live" && it.key=="clock_size"};val root=intPreferencesKey(f.key);val own=intPreferencesKey(f.key+"_p1");val title=stringPreferencesKey("home_row_title")
  SharingPolicy.install(SharingRules().withScope(f,1,SharingScope.THIS_PROFILE).encode()) {true}
  val raw=Memory(preferencesOf(root to 40,own to 24,title to "Original"));val store=SharingLiveStore(raw,MutableStateFlow(1))
  store.edit {it[root]=32;it[title]="Changed"}
  assertEquals(40,raw.value.value[root]);assertEquals(32,raw.value.value[own]);assertEquals("Changed",raw.value.value[title]);assertEquals(32,store.data.first()[root])
 }
}
