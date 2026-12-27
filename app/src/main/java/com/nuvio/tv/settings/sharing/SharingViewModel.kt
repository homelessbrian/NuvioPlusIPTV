package com.nuvio.tv.settings.sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.livetv.data.LiveTvPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import javax.inject.Inject

@HiltViewModel
internal class SharingViewModel @Inject constructor(
    private val native: SharingNative, private val live: LiveTvPreferences,
    val profileManager: ProfileManager, private val auth: AuthManager,
    private val cloudSync: com.nuvio.tv.livetv.sync.LiveTvCloudSync,
) : ViewModel(), SharingValues {
    val rules=SharingPolicy.state
    val cloud=cloudSync.state
    val parts=cloudSync.enabledParts
    fun setPart(part:com.nuvio.tv.livetv.sync.SyncPart,on:Boolean)=cloudSync.setPart(part,on)
    private val mutableProfiles=MutableStateFlow<List<SharingProfile>>(emptyList())
    val profileList=mutableProfiles.asStateFlow()
    private val mutableBusy=MutableStateFlow(false)
    val busy=mutableBusy.asStateFlow()
    private val mutableMessage=MutableStateFlow<String?>(null)
    val message=mutableMessage.asStateFlow()
    private val mutex=Mutex()
    val copier=SharingCopy(this)
    init { viewModelScope.launch { profileManager.profiles.collect { mutableProfiles.value=it.map { p -> SharingProfile(p.id,p.name,p.name) } } } }
    override suspend fun profiles()=native.profileList()
    override fun profileIdentity(profile:Int)=profileManager.profiles.value.firstOrNull {it.id==profile}?.name.orEmpty()
    override fun accountIdentity()=auth.currentUserId.orEmpty()
    override suspend fun read(profile: Int,fields: List<SharingField>) =
        native.read(profile,fields.filter { it.owner!="live" })+live.sharingRead(profile,fields.filter { it.owner=="live" })
    override suspend fun write(profile: Int,fields: List<SharingField>,values: Map<String,JsonElement>,guard:()->Unit) {
        guard()
        check(profileManager.isPrimaryProfileActive || profile==profileManager.activeProfileId.value) { "Open the main profile to change other profiles." }
        check(profiles().any { it.id==profile }) { "This profile was removed." }
        native.write(profile,fields.filter { it.owner!="live" },values,guard)
        live.sharingWrite(profile,fields.filter { it.owner=="live" },values,guard)
    }
    override suspend fun refresh(profile: Int) {}
    fun clearMessage() { mutableMessage.value=null }
    fun run(mutates:Boolean=true,onSuccess:()->Unit={},action: suspend SharingViewModel.()->Unit) { viewModelScope.launch {
        if(!mutex.tryLock()) return@launch
        mutableBusy.value=true; mutableMessage.value=null
        var transaction:Long?=null
        try {transaction=SharingTransactions.begin();kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {action()}; onSuccess() } catch(e:kotlinx.coroutines.CancellationException) {throw e} catch(e: Exception) { mutableMessage.value=e.message ?: "Settings could not be saved." }
        finally {transaction?.let(SharingTransactions::finish);if(mutates) SharingPolicy.changed();mutableBusy.value=false;mutex.unlock()}
    } }
    suspend fun setScope(field: SharingField,scope: SharingScope) {
        val id=profileManager.activeProfileId.value
        require(field.canCopy)
        check(scope==SharingScope.THIS_PROFILE || profileManager.isPrimaryProfileActive || field.id in SharingPolicy.current.allProfiles) { "Open the main profile to share with all profiles." }
        val account=accountIdentity()
        val prior=SharingPolicy.current
        if(scope==SharingScope.ALL_PROFILES && !profileManager.isPrimaryProfileActive) {
            check(accountIdentity()==account && profileManager.activeProfileId.value==id) {"The profile changed. Try again."}
            SharingPolicy.save(AccountSwitches.chooseScope(prior,field,id,scope,joining=true),prior.revision)
            return
        }
        val value=read(id,listOf(field))
        val at=if(scope==SharingScope.ALL_PROFILES) 1 else id
        val guard={check(accountIdentity()==account && profileManager.activeProfileId.value==id) { "The profile changed. Try again." }}
        if(field.owner=="live") live.sharingWrite(id,listOf(field),value,guard,scope==SharingScope.ALL_PROFILES)
        else native.write(id,listOf(field),value,guard,scope==SharingScope.ALL_PROFILES)
        SharingPolicy.save(AccountSwitches.chooseScope(prior,field,id,scope),prior.revision)
    }
    suspend fun setSync(field: SharingField,on: Boolean) {
        val id=profileManager.activeProfileId.value
        val before=SharingPolicy.current
        SharingPolicy.save(AccountSwitches.choose(before, field, id, on),before.revision)
    }
    /** "All settings in this group": one save for the whole group; settings that can't change are skipped. */
    suspend fun setScopeAll(fields: List<SharingField>, scope: SharingScope) {
        val id=profileManager.activeProfileId.value
        val primary=profileManager.isPrimaryProfileActive
        val prior=SharingPolicy.current
        val todo=fields.filter { it.canCopy && prior.scope(it,id)!=scope && (scope==SharingScope.THIS_PROFILE || primary || it.id in prior.allProfiles) }
        if(todo.isEmpty()) return
        val account=accountIdentity()
        if(scope==SharingScope.ALL_PROFILES && !primary) {
            SharingPolicy.save(todo.fold(prior) { r,f -> AccountSwitches.chooseScope(r,f,id,scope,joining=true) },prior.revision)
            return
        }
        val values=read(id,todo)
        val guard={check(accountIdentity()==account && profileManager.activeProfileId.value==id) { "The profile changed. Try again." }}
        val all=scope==SharingScope.ALL_PROFILES
        todo.filter { it.owner=="live" }.takeIf { it.isNotEmpty() }?.let { live.sharingWrite(id,it,values,guard,all) }
        todo.filter { it.owner!="live" }.takeIf { it.isNotEmpty() }?.let { native.write(id,it,values,guard,all) }
        SharingPolicy.save(todo.fold(prior) { r,f -> AccountSwitches.chooseScope(r,f,id,scope) },prior.revision)
    }
    suspend fun setSyncAll(fields: List<SharingField>,on: Boolean) {
        val id=profileManager.activeProfileId.value
        val before=SharingPolicy.current
        val todo=fields.filter { !it.ownerManaged && it.deviceOnly==null }
        if(todo.isEmpty()) return
        SharingPolicy.save(todo.fold(before) { r,f -> AccountSwitches.choose(r, f, id, on) },before.revision)
    }
    suspend fun apply(preview: SharingCopyPreview) {
        check(profileManager.isPrimaryProfileActive) {"Open the main profile to copy settings."}
        var expected=SharingPolicy.current.revision
        copier.apply(preview,SharingPolicy.current) { next -> SharingPolicy.save(next,expected); expected=SharingPolicy.current.revision }
        mutableMessage.value=SharingMessages.COPIED
    }
}
