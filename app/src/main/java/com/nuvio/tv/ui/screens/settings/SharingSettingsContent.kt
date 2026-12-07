@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.nuvio.tv.ui.screens.settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sync.SyncPart
import com.nuvio.tv.settings.sharing.*
import com.nuvio.tv.ui.theme.NuvioTheme

private class SharingFocus {
 var entry:FocusRequester?=null
 val requests=mutableMapOf<String,FocusRequester>()
 val last=mutableMapOf<String,String>()
 fun modifier(route:String,key:String)=Modifier.focusRequester(requests.getOrPut("$route::$key") {FocusRequester()}).then(if(key==BACK && entry!=null) Modifier.focusRequester(entry!!) else Modifier)
 fun forget(route:String) {requests.keys.removeAll {it.startsWith("$route::")};last.remove(route)}
 suspend fun restore(route:String) {
  withFrameNanos {};withFrameNanos {}
  val request=requests["$route::${last[route] ?: BACK}"] ?: requests["$route::$BACK"]
  runCatching {request?.requestFocus()}.onFailure {runCatching {requests["$route::$BACK"]?.requestFocus()}}
 }
}
private const val BACK="back"
private const val REVIEW="review"
@Composable
private fun SharingActionRow(focus:SharingFocus,route:String,title:String,subtitle:String?,value:String?=null,onClick:()->Unit,enabled:Boolean=true,key:String=title) {
 SettingsActionRow(title,subtitle,value,onClick,modifier=focus.modifier(route,key),onFocused={focus.last[route]=key},enabled=enabled)
}
@Composable
private fun SharingToggleRow(focus:SharingFocus,route:String,title:String,subtitle:String?,checked:Boolean,onToggle:()->Unit,enabled:Boolean=true,key:String=title) {
 SettingsToggleRow(title,subtitle,checked,onToggle,modifier=focus.modifier(route,key),onFocused={focus.last[route]=key},enabled=enabled)
}

@Composable
internal fun SharingSettingsContent(onBack:()->Unit,initialFocusRequester:FocusRequester?=null,allowDetailAutofocus:Boolean=true,vm:SharingViewModel=hiltViewModel()) {
 val context=LocalContext.current
 val rules by vm.rules.collectAsState(); val profiles by vm.profileList.collectAsState()
 val active by vm.profileManager.activeProfileId.collectAsState(); val busy by vm.busy.collectAsState(); val message by vm.message.collectAsState()
 val cloud by vm.cloud.collectAsState(); val parts by vm.parts.collectAsState()
 var category by remember { mutableStateOf<SharingCategory?>(null) }; var field by remember { mutableStateOf<SharingField?>(null) }
 var part by remember { mutableStateOf<SyncPart?>(null) }
 var copy by remember { mutableStateOf(false) }; var source by remember { mutableIntStateOf(active) }
 var targets by remember { mutableStateOf(setOf<Int>()) }; var selected by remember { mutableStateOf(setOf<String>()) }
 var preview by remember { mutableStateOf<SharingCopyPreview?>(null) }; var picker by remember { mutableStateOf<String?>(null) }
 var query by remember { mutableStateOf("") }; var search by remember { mutableStateOf(false) }
 val launch by SharingLaunch.pending.collectAsState()
 LaunchedEffect(launch) { val mode=launch ?: return@LaunchedEffect; SharingLaunch.pending.value=null; field=null; category=null; part=null; preview=null; query=""; copy=mode==SharingLaunch.Mode.COPY && active==1; SharingLaunch.copyTarget?.let {t-> if(copy && t!=1) {source=1;targets=setOf(t)} }; SharingLaunch.copyTarget=null }
 fun label(f:SharingField)=context.getString(SharingStrings.label(f))
 fun section(f:SharingField)=context.getString(SharingStrings.section(f.section))
 fun categoryTitle(c:SharingCategory)=context.getString(SharingStrings.category(c))
 fun partTitle(p:SyncPart)=syncPartLabels(context,p).first
 fun count(n:Int)=context.resources.getQuantityString(R.plurals.sharing_settings_count,n,n)
 fun syncValue(f:SharingField)=context.getString(if(rules.canSync(f,active)) R.string.sharing_syncs else R.string.sharing_no_sync)
 fun scopeValue(f:SharingField)=context.getString(if(!f.profiled || rules.scope(f,active)==SharingScope.ALL_PROFILES) R.string.sharing_all_profiles else R.string.sharing_this_profile)
 fun back() { when {field!=null->field=null;part!=null->part=null;category!=null->{category=null;query=""};query.isNotBlank()->query="";preview!=null->preview=null;copy->copy=false;else->onBack()} }
 BackHandler(enabled=allowDetailAutofocus) {if(!busy) back()}
 val route="$active:$copy:${category?.name}:${part?.name}:${field?.id}:${preview!=null}:${query.isNotBlank()}"
 val focus=remember {SharingFocus()}
 focus.entry=initialFocusRequester
 val states=remember {linkedMapOf<String,androidx.compose.foundation.lazy.LazyListState>()}
 val listState=remember(route) {
  states.remove(route)?.also {states[route]=it} ?: androidx.compose.foundation.lazy.LazyListState().also {
   states[route]=it
   if(states.size>20) {val old=states.keys.first();states.remove(old);focus.forget(old)}
  }
 }
 var focusReview by remember {mutableStateOf(false)}
 var lastQuery by remember {mutableStateOf(query)}
 LaunchedEffect(route,busy,picker,search,query,message,allowDetailAutofocus) {
  if(query!=lastQuery) {if(category!=null || query.isNotBlank()) {focus.last[route]=BACK;listState.scrollToItem(0)};lastQuery=query}
  if(focusReview) {listState.scrollToItem(0);focus.last[route]=REVIEW;focusReview=false}
  if(allowDetailAutofocus && !busy && picker==null && !search) focus.restore(route)
 }
 val title=when {
  field!=null->label(field!!)
  part!=null->partTitle(part!!)
  category!=null->categoryTitle(category!!)
  preview!=null->stringResource(R.string.sharing_review_title)
  copy->stringResource(R.string.sharing_copy_title)
  else->stringResource(R.string.settings_sharing_title)
 }
 Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(NuvioTheme.spacing.md)) {
  SettingsDetailHeader(title=title,subtitle=stringResource(if(copy) R.string.sharing_copy_subtitle else R.string.sharing_subtitle))
  LazyColumn(Modifier.weight(1f),state=listState,verticalArrangement=Arrangement.spacedBy(NuvioTheme.spacing.md)) {
   item { SharingActionRow(focus,route,context.getString(R.string.sharing_back),null,onClick={back()},enabled=!busy,key=BACK) }
   message?.let {m-> item { SharingActionRow(focus,route,context.getString(SharingMessages.of(m)),context.getString(R.string.sharing_dismiss),onClick=vm::clearMessage,key="message") } }
   when {
    preview!=null -> {
     val p=preview!!
     item { SharingActionRow(focus,route,context.getString(R.string.sharing_copy_direction,p.source.name,p.targets.joinToString { it.name }),context.getString(R.string.iptv_sharing_copy_summary,count(p.fields.size),context.getString(R.string.sharing_copy_review_note)),onClick={},key="summary") }
     items(p.fields,key={it.id}) { f->SharingActionRow(focus,route,label(f),categoryTitle(f.category),onClick={preview=null;category=f.category;query=""},key=f.id) }
     item { SharingActionRow(focus,route,context.getString(R.string.sharing_apply_copy),null,onClick={vm.run {apply(p);preview=null;copy=false;selected=emptySet()}},enabled=!busy,key="apply") }
    }
    field!=null -> {
     val f=field!!
     item { SettingsGroupCard {
      if(f.ownerManaged) SharingActionRow(focus,route,context.getString(R.string.sharing_managed_separately),f.deviceOnly?.let {SharingStrings.device(it)}?.let { context.getString(it) },onClick={},enabled=false,key="managed")
      else {
       SharingActionRow(focus,route,context.getString(R.string.sharing_use_for),context.getString(if(!f.profiled) R.string.sharing_use_for_device_wide else R.string.sharing_use_for_note),value=scopeValue(f),onClick={picker="scope"},enabled=f.profiled && !busy,key="scope")
       if(f.deviceOnly!=null) SharingActionRow(focus,route,context.getString(R.string.sharing_kept_on_device),SharingStrings.device(f.deviceOnly!!)?.let { context.getString(it) },onClick={},enabled=false,key="device")
       else {
        val follows=SharingMessages.partOf(f)?.takeIf {rules.syncChoice(f,active)==null}
        val note=when {
         follows!=null->context.getString(R.string.sharing_sync_follows_part,partTitle(follows))
         f.performance->context.getString(R.string.sharing_sync_performance_note)
         else->context.getString(R.string.sharing_sync_note)
        }
        SharingToggleRow(focus,route,context.getString(R.string.sharing_sync_devices),note,rules.canSync(f,active),{vm.run {setSync(f,!rules.canSync(f,active))}},enabled=!busy,key="sync")
       }
      }
     } }
    }
    part!=null -> {
     val p=part!!
     item { SharingToggleRow(focus,route,context.getString(R.string.sharing_part_whole),syncPartLabels(context,p).second,p in parts,{vm.setPart(p,p !in parts)},enabled=!busy,key="part") }
     val rows=SharingCatalog.fields.filter {SharingMessages.partOf(it)==p && !it.ownerManaged && it.deviceOnly==null}
     items(rows,key={it.id}) {f-> SharingActionRow(focus,route,label(f),section(f),value=syncValue(f),onClick={field=f},key=f.id) }
    }
    category!=null || query.isNotBlank() -> {
     item {SharingActionRow(focus,route,context.getString(R.string.sharing_search),null,value=query.takeIf {it.isNotBlank()},onClick={search=true},key="search")}
     val rows=SharingCatalog.fields.filter {(category==null || it.category==category) && (query.isBlank() || (label(it)+" "+section(it)+" "+it.label).contains(query,true)) && (!copy || it.canCopy)}
     items(rows,key={it.id}) {f->
      if(copy) SharingToggleRow(focus,route,label(f),section(f),f.id in selected,{selected=if(f.id in selected) selected-f.id else selected+f.id},enabled=!busy,key=f.id)
      else SharingActionRow(focus,route,label(f),section(f),value=if(f.ownerManaged) context.getString(R.string.sharing_managed_separately) else if(f.deviceOnly!=null) context.getString(R.string.sharing_device_only) else context.getString(R.string.sharing_value_pair,scopeValue(f),syncValue(f)),onClick={field=f},key=f.id)
     }
     if(copy) item {SharingActionRow(focus,route,context.getString(R.string.sharing_done_selecting),count(selected.size),onClick={category=null;query="";focusReview=selected.isNotEmpty() && targets.isNotEmpty()},key="done")}
    }
    else -> {
     if(copy) {
      item {SettingsGroupCard {
       SharingActionRow(focus,route,context.getString(R.string.sharing_copy_from),null,value=profiles.firstOrNull {it.id==source}?.name ?: context.getString(R.string.sharing_main_profile),onClick={picker="source"},enabled=!busy,key="from")
       SharingActionRow(focus,route,context.getString(R.string.sharing_copy_to),null,value=profiles.filter {it.id in targets}.joinToString {it.name}.ifEmpty {context.getString(R.string.sharing_choose_profiles)},onClick={picker="targets"},enabled=!busy,key="to")
      }}
      item {SharingActionRow(focus,route,context.getString(R.string.sharing_review_title),count(selected.size),onClick={vm.run(mutates=false) {preview=copier.preview(source,targets,selected.mapNotNull(SharingCatalog.byId::get),SharingPolicy.current)}},enabled=!busy && selected.isNotEmpty() && targets.isNotEmpty(),key=REVIEW)}
     } else {
      item {SettingsSectionLabel(context.getString(R.string.sharing_group_profiles))}
      item {SettingsGroupCard {
       SharingActionRow(focus,route,context.getString(R.string.sharing_copy_title),context.getString(if(active==1) R.string.sharing_copy_row_summary else R.string.sharing_copy_main_only),onClick={copy=true},enabled=active==1 && !busy,key="copy")
       SharingActionRow(focus,route,context.getString(R.string.sharing_search),context.getString(R.string.sharing_search_summary),onClick={search=true},key="search")
      }}
      item {SettingsSectionLabel(context.getString(R.string.sharing_group_sync))}
      if(!cloud.enabled) item {SharingActionRow(focus,route,context.getString(R.string.sharing_group_sync_off),null,onClick={},enabled=false,key="sync_off")}
      else items(SyncPart.values().toList(),key={"part_"+it.name}) {p->
       SharingActionRow(focus,route,partTitle(p),context.getString(R.string.sharing_part_open),value=context.getString(if(p in parts) R.string.iptv_settings_on else R.string.playback_afr_off),onClick={part=p},enabled=!busy,key="part_"+p.name)
      }
      item {SettingsSectionLabel(context.getString(R.string.sharing_group_settings))}
     }
     items(SharingCategory.entries.filter {c->SharingCatalog.fields.any {it.category==c && (!copy || it.canCopy)}},key={it.name}) {c->
      val n=SharingCatalog.fields.count {it.category==c && (if(copy) it.id in selected else true)}
      SharingActionRow(focus,route,categoryTitle(c),if(copy) context.getString(R.string.sharing_selected_count,n) else count(n),onClick={category=c},key=c.name)
     }
    }
   }
  }
 }
 when(picker) {
  "scope"->field?.let {f->SettingsSingleChoiceDialog(context.getString(R.string.sharing_use_for),SharingScope.entries.filter {it==SharingScope.THIS_PROFILE || active==1 || f.id in rules.allProfiles}.map {SettingsPickerOption(it,context.getString(if(it==SharingScope.THIS_PROFILE) R.string.sharing_this_profile else R.string.sharing_all_profiles))},rules.scope(f,active),{value->picker=null;vm.run {setScope(f,value)}},{picker=null})}
  "source"->SettingsSingleChoiceDialog(context.getString(R.string.sharing_copy_from),profiles.map {SettingsPickerOption(it.id,it.name)},source,{source=it;targets=targets-it;picker=null},{picker=null})
  "targets"->SettingsMultiChoiceDialog(context.getString(R.string.sharing_copy_to),profiles.filter {it.id!=source}.map {SettingsPickerOption(it.id,it.name)},targets.toList(),{targets=it.toSet();picker=null},{picker=null})
 }
 if(search) com.nuvio.tv.livetv.ui.TextInputDialog(title=context.getString(R.string.sharing_search),initial=query,hint=context.getString(R.string.sharing_search_hint),confirmLabel=context.getString(R.string.sharing_search_confirm),onConfirm={query=it;search=false},onDismiss={search=false})
}
