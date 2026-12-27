package com.nuvio.tv.settings.sharing
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class SettingsSharingTest {
 @AfterTest fun resetPolicy() {install();SharingPolicy.legacyChoice={null};SharingTransfer.profileSlot={null}}
 private val portable=SharingField("test","language","Language",SharingCategory.APPEARANCE,"Theme",true)
 private val heavy=portable.copy(key="buffer",performance=true)
 private fun raw(v:String)=SharingValue.encode(v)
 private fun install(rules:SharingRules=SharingRules()) {SharingPolicy.install(rules.encode()) {true}}
 @Test fun portableAndPerformanceDefaultsDiffer() {assertTrue(SharingRules().canSync(portable,1));assertFalse(SharingRules().canSync(heavy,1))}
 @Test fun performanceMayBeExplicitlyShared() {assertTrue(SharingRules().withSync(heavy,2,true).canSync(heavy,2))}
 @Test fun credentialsCannotBeCopiedOrShared() {val f=portable.copy(deviceOnly="Account authorization",ownerManaged=true);assertFalse(f.canCopy);assertFalse(SharingRules().canSync(f,1))}
 @Test fun profileScopeDoesNotEnableDeviceSync() {val r=SharingRules().withScope(portable,2,SharingScope.ALL_PROFILES).withSync(portable,2,false);assertEquals(SharingScope.ALL_PROFILES,r.scope(portable,3));assertFalse(r.canSync(portable,3))}
 @Test fun receivingOneMembershipKeepsOtherOverrides() {val r=SharingRules().withScope(portable,3,SharingScope.THIS_PROFILE).join(portable,2);assertEquals(SharingScope.THIS_PROFILE,r.scope(portable,3));assertEquals(SharingScope.ALL_PROFILES,r.scope(portable,2))}
 @Test fun deletedProfileLosesItsOwnPolicy() {val r=SharingRules().manage(portable,2).withScope(portable,2,SharingScope.THIS_PROFILE).withSync(portable,2,false).withoutProfile(2);assertFalse(r.isManaged(portable,2));assertNull(r.syncChoice(portable,2))}
 @Test fun policyContainsChoicesAndNoValues() {val r=SharingRules().withSync(heavy,2,true).manage(heavy,2);val decoded=SharingRules.decode(r.encode());assertTrue(decoded.canSync(heavy,2));assertTrue(decoded.isManaged(heavy,2));assertFalse(r.encode().contains("Language"))}
 @Test fun invalidPolicyDoesNotInventChoices() {assertEquals(SharingRules(),SharingRules.decode("broken"));assertEquals(SharingRules(),SharingRules.decode(buildJsonObject {put("version",99)}.toString()))}
 @Test fun nestedCopyPreservesSiblingsAndUnknownKeys() {
  val f=portable.copy(path=listOf("audio","language"))
  val original=raw(buildJsonObject {put("audio",buildJsonObject {put("language","fr");put("volume",5)});put("future",true)}.toString())
  val patch=buildJsonObject {put("t","json");put("v","en")}
  val out=SharingSnapshot.patch(original,listOf(f),mapOf(f.id to patch))!!
  val doc=Json.parseToJsonElement(out.jsonObject.getValue("v").jsonPrimitive.content).jsonObject
  assertEquals(JsonPrimitive(5),doc.getValue("audio").jsonObject["volume"]);assertEquals(JsonPrimitive(true),doc["future"]);assertEquals(JsonPrimitive("en"),doc.getValue("audio").jsonObject["language"])
 }
 @Test fun nestedResetOnlyRemovesTheSelectedLeaf() {val f=portable.copy(path=listOf("one"));val original=raw(buildJsonObject {put("one",1);put("two",2)}.toString());val out=SharingSnapshot.patch(original,listOf(f),emptyMap())!!;assertEquals(buildJsonObject {put("two",2)}.toString(),out.jsonObject.getValue("v").jsonPrimitive.content)}
 @Test fun rawValueTypesAreValidated() {assertFalse(SharingSnapshot.valid(buildJsonObject {put("t","f");put("v","NaN")}));assertFalse(SharingSnapshot.valid(buildJsonObject {put("t","unknown");put("v",1)}))}
 @Test fun defaultOffLiveChoiceIsStrippedAndKeptLocally() {install();val f=SharingCatalog.fields.first {it.owner=="live" && it.performance && it.path.isEmpty() && it.deviceOnly==null};val incoming=JsonObject(mapOf(f.key to raw("remote")));val local=JsonObject(mapOf(f.key to raw("local")));assertFalse(f.key in SharingTransfer.live(incoming,strip=true));assertEquals(local[f.key],SharingTransfer.live(incoming,local)[f.key])}
 @Test fun explicitChoiceOverridesCoarseCategoryOff() {val f=SharingCatalog.fields.first {it.owner=="live" && it.path.isEmpty() && it.deviceOnly==null};install(SharingRules().withSync(f,1,true));val incoming=JsonObject(mapOf(f.key to raw("chosen")));assertEquals(incoming[f.key],SharingTransfer.live(incoming,legacy={false},strip=true)[f.key])}
 @Test fun liveRoutingWritesOnlyThePersonalSlot() {val f=SharingCatalog.fields.first {it.owner=="live" && it.defaultAllProfiles && it.profiled && it.path.isEmpty() && it.deviceOnly==null};install(SharingRules().withScope(f,2,SharingScope.THIS_PROFILE));val original=mapOf(f.key to raw("main"),SharingLiveRouting.own(f.key,2) to raw("other"));val visible=SharingLiveMap.project(original,2);assertEquals(raw("other"),visible[f.key]);val routed=SharingLiveMap.route(original,visible,visible+(f.key to raw("edited")),2);assertEquals(raw("main"),routed[f.key]);assertEquals(raw("edited"),routed[SharingLiveRouting.own(f.key,2)])}
 @Test fun everySettingHasTranslatableText() {for(f in SharingCatalog.fields) {assertTrue(SharingStrings.label(f)!=com.nuvio.tv.R.string.sharing_unknown_setting,f.id);assertTrue(SharingStrings.section(f.section)!=com.nuvio.tv.R.string.sharing_unknown_setting,f.id);f.deviceOnly?.let {assertTrue(SharingStrings.device(it)!=null,f.id)}}}
 @Test fun choicesMissingFromTheListCanBeSharedAndSynced() {for(key in listOf("modern_size","modern_full_bar","modern_flags","detailed_guide_rows","clean_channel_names","sports#cardDesign","sports#leagueOrder")) {val f=SharingCatalog.byId.getValue("live/$key");assertTrue(f.canCopy,key);assertTrue(f.defaultAllProfiles,key);assertTrue(SharingRules().canSync(f,1),key)}}
 @Test fun catalogueHasNoDuplicateFieldsOrMixedRootAndLeaves() {assertEquals(SharingCatalog.fields.size,SharingCatalog.byId.size);for(group in SharingCatalog.fields.groupBy {it.owner to it.key}.values) assertFalse(group.any {it.path.isEmpty()} && group.any {it.path.isNotEmpty()})}
 @Test fun sensitiveOwnersCannotEnterTheBridge() {assertFalse(SharingField("live","playlists","Playlists",SharingCategory.SERVICES,"",false).canBridge)}
 private class Values:SharingValues {
  var account="one";var ids=listOf(SharingProfile(1,"Main"),SharingProfile(2,"Other"));var writes=0;var failAt:Int?=null
  val data=mutableMapOf<Int,Map<String,JsonElement>>()
  override suspend fun profiles()=ids
  override fun accountIdentity()=account
  override suspend fun read(profile:Int,fields:List<SharingField>)=data[profile].orEmpty().filterKeys {k->fields.any {it.id==k}}
  override suspend fun write(profile:Int,fields:List<SharingField>,values:Map<String,JsonElement>,guard:()->Unit) {guard();writes++;val out=data[profile].orEmpty().toMutableMap();for(f in fields) if(f.id in values) out[f.id]=values.getValue(f.id) else out.remove(f.id);data[profile]=out;if(writes==failAt) {failAt=null;error("Synthetic write failure")}}
  override suspend fun refresh(profile:Int) {}
 }
 @Test fun copyingIsSelectiveAndIndependent()=runTest {val v=Values();v.data[1]=mapOf(portable.id to raw("en"));v.data[2]=mapOf(portable.id to raw("fr"),"history" to raw("keep"));val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());var rules=SharingRules();c.apply(p,rules) {rules=it};assertEquals(raw("en"),v.data[2]?.get(portable.id));assertEquals(raw("keep"),v.data[2]?.get("history"));assertEquals(SharingScope.THIS_PROFILE,rules.scope(portable,2))}
 @Test fun copyRefusesChangedAccount()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.account="two";assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesRemovedProfile()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.ids=v.ids.take(1);assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesChangedSource()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.data[1]=mapOf(portable.id to raw("new"));assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesChangedDestination()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.data[2]=mapOf(portable.id to raw("new"));assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesChangedSharingPolicy()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());assertFailsWith<IllegalStateException> {c.apply(p,SharingRules(revision=1)) {}};assertEquals(0,v.writes)}

 @Test fun sharedSyncFlagSurvivesTheMainProfileLeaving() {
  val r=SharingRules().withScope(portable,1,SharingScope.ALL_PROFILES).withSync(portable,1,true).withScope(portable,1,SharingScope.THIS_PROFILE).withSync(portable,1,false)
  assertFalse(r.canSync(portable,1));assertTrue(r.canSyncShared(portable));assertTrue(r.canSync(portable,2))
 }
 @Test fun explicitLegacyChoicesArePreservedWithoutChangingNewDefaults() {
  install();SharingPolicy.legacyChoice={false}
  assertFalse(SharingRules().canSync(portable,1));assertTrue(SharingRules().withSync(portable,1,true).canSync(portable,1))
 }
 @Test fun policyIsIsolatedByAccount() {
  install();var account="a";val saved=mutableMapOf<String,String>()
  SharingPolicy.bindAccount({account},{saved[it]},{id,text->saved[id]=text;true})
  SharingPolicy.saveNow(SharingRules().withSync(portable,1,false))
  account="b";assertTrue(SharingPolicy.current.canSync(portable,1))
  account="a";assertFalse(SharingPolicy.current.canSync(portable,1))
 }
 @Test fun deliberateBackupPreservesDeviceSyncSwitches() {
  install(SharingRules().withSync(heavy,1,true))
  val snapshot=SharingBackup.encode(JsonObject(mapOf("synthetic" to raw("value"))))
  val restored=SharingBackup.decode(JsonObject(mapOf(SharingBackup.KEY to snapshot)))!!
  assertTrue(restored.first.canSync(heavy,1));assertEquals(raw("value"),restored.second["synthetic"])
 }
 @Test fun legacyMatchedCopyPreservesIndependentlyScopedFields() {
  val f=SharingCatalog.fields.first {it.coreFeature!=null && it.path.isEmpty() && it.canCopy}
  install(SharingRules().withScope(f,1,SharingScope.THIS_PROFILE))
  val source=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"source")})}
  val target=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"target")})}
  assertEquals(target,SharingTransfer.core(source,target,2,sourceProfile=1,respectDeviceSync=false))
 }
 @Test fun legacyMatchedCopyStillWorksWhenOnlyDeviceSyncIsOff() {
  val f=SharingCatalog.fields.first {it.coreFeature!=null && it.path.isEmpty() && it.canCopy}
  install(SharingRules().withSync(f,2,false))
  val source=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"source")})}
  val target=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"target")})}
  assertEquals(source,SharingTransfer.core(source,target,2,sourceProfile=1,respectDeviceSync=false))
 }
 @Test fun partialCopyFailureRestoresOnlyItsWritesAndPolicy()=runTest {
  val v=Values();v.data[1]=mapOf(portable.id to raw("source"));v.data[2]=mapOf(portable.id to raw("target"),"history" to raw("keep"))
  val c=SharingCopy(v);val preview=c.preview(1,setOf(2),listOf(portable),SharingRules());var rules=SharingRules();v.failAt=1
  assertFailsWith<IllegalStateException> {c.apply(preview,rules) {rules=it}}
  assertEquals(raw("target"),v.data[2]?.get(portable.id));assertEquals(raw("keep"),v.data[2]?.get("history"));assertEquals(SharingRules(),rules)
 }

 @Test fun sharedWireIsIndependentOfTheDetachedMainProfile() {
  val f=SharingCatalog.fields.first {it.profiled && it.canBridge && it.valueType=="str" && !it.performance}
  install(SharingRules().withScope(f,1,SharingScope.ALL_PROFILES).withScope(f,1,SharingScope.THIS_PROFILE).withSync(f,1,false).withSync(f,2,true))
  assertEquals(SharingTransfer.wire(f,2),SharingTransfer.wire(f,3));assertNotEquals(SharingTransfer.wire(f,1),SharingTransfer.wire(f,2))
  val incoming=SharingTransfer.incoming(SharingTransfer.wire(f,2),SharingTransfer.entry(f,2,raw("value")))!!
  assertTrue(incoming.shared);assertEquals(SharingScope.ALL_PROFILES,incoming.scope)
 }
 @Test fun parentalAuthorizationRemainsWithItsExistingSecureOwner() {
  install();val f=SharingCatalog.fields.first {it.owner=="live" && it.key=="parental_pin"}
  assertFalse(f.canCopy);assertFalse(f.canBridge)
  val data=JsonObject(mapOf(f.key to raw("synthetic")))
  assertEquals(data,SharingTransfer.live(data,strip=true))
 }

 @Test fun credentialsInTheActualCatalogueStayWithTheirOwners() {
  for(f in SharingCatalog.fields.filter {it.ownerManaged}) {assertFalse(f.canCopy,f.id);assertFalse(f.canBridge,f.id);assertFalse(SharingRules().canSync(f,1),f.id)}
 }
 @Test fun deviceBoundChoicesMayBeCopiedOnThisDeviceButNeverSynced() {
  val f=portable.copy(deviceOnly="Choose a folder or app on this device.")
  assertTrue(f.canCopy);assertFalse(f.canBridge);assertFalse(SharingRules().canSync(f,1))
 }
 @Test fun deviceWideFlagsHaveOneChoiceAcrossProfiles() {
  val f=portable.copy(profiled=false)
  val r=SharingRules().withSync(f,3,false).manage(f,3)
  assertFalse(r.canSync(f,1));assertFalse(r.canSync(f,2));assertTrue(r.isManaged(f,1))
 }

 @Test fun creatingSharedDefaultsKeepsOtherProfilesIndependent() {
  val r=SharingRules().withScope(portable,3,SharingScope.THIS_PROFILE).withScope(portable,1,SharingScope.ALL_PROFILES)
  assertEquals(SharingScope.THIS_PROFILE,r.scope(portable,3));assertEquals(SharingScope.ALL_PROFILES,r.scope(portable,2))
 }
 @Test fun aNewScopeKeepsTheExistingDeviceSyncOptOut() {
  val own=SharingRules().withSync(portable,2,false).withScope(portable,2,SharingScope.ALL_PROFILES)
  assertFalse(own.canSync(portable,2))
  val shared=SharingRules().withScope(portable,1,SharingScope.ALL_PROFILES).withSync(portable,1,false).withScope(portable,1,SharingScope.THIS_PROFILE)
  assertFalse(shared.canSync(portable,1))
 }
 @Test fun incomingDefaultsIdentifyExistingPrivateDeviceChoicesBeforeMovingStorage() {
  val r=SharingRules().withSync(portable,2,false).manage(portable,2)
  assertEquals(listOf(2),r.privateSyncOverrides(portable,setOf(1,2,3)))
  assertTrue(r.withScope(portable,2,SharingScope.THIS_PROFILE).privateSyncOverrides(portable,setOf(1,2,3)).isEmpty())
 }

 @org.junit.Test fun `a setting Nuvio's account carries stays with it after Applies to`() {
  val field=SharingCatalog.byId.getValue("profile:player_settings/skip_silence")
  val applied=SharingRules().withSync(field,1,true).manage(field,1)
  org.junit.Assert.assertTrue(applied.handledByNuvio(field,1))
  // Held back until someone picked "All devices"; Nuvio carries it without that now.
  org.junit.Assert.assertTrue(SharingRules().canSync(field,1))
  org.junit.Assert.assertFalse(SharingRules().withSync(field,1,false).canSync(field,1))
  // One value for all profiles can't live in Nuvio's per-profile copy.
  org.junit.Assert.assertFalse(SharingRules().withScope(field,1,SharingScope.ALL_PROFILES).handledByNuvio(field,1))
  org.junit.Assert.assertFalse(SharingCatalog.byId.getValue("profile:player_settings/night_mode").nuvioSynced)
 }

 @org.junit.Test fun `a value held off the account stays on this TV for the first pull only`() {
  val field=SharingCatalog.byId.getValue("profile:player_settings/skip_silence")
  org.junit.Assert.assertTrue(SharingRules().heldBefore(field,1))
  org.junit.Assert.assertFalse(SharingRules().handBack(1).heldBefore(field,1))
  org.junit.Assert.assertFalse(SharingRules().withSync(field,1,false).heldBefore(field,1))
  org.junit.Assert.assertTrue(SharingRules.decode(SharingRules().handBack(1).encode()).handedBack.contains("1"))
 }

 @org.junit.Test fun `a box or screen setting stays on this TV until it is shared`() {
  val field=SharingCatalog.byId.getValue("profile:layout_settings/card_depth_enabled")
  org.junit.Assert.assertFalse(SharingRules().canSync(field,1))
  org.junit.Assert.assertFalse(SharingRules().heldBefore(field,1))
  val shared=SharingRules().withSync(field,1,true).manage(field,1)
  org.junit.Assert.assertTrue(shared.handledByNuvio(field,1) && shared.canSync(field,1))
  org.junit.Assert.assertEquals(32,SharingCatalog.fields.filter { it.boxOrScreen }.map { it.id }.distinct().size)
 }
}
