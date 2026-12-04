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
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.settings.sharing.*
import com.nuvio.tv.ui.theme.NuvioTheme

private class SharingFocus {
 var entry:FocusRequester?=null
 val requests=mutableMapOf<String,FocusRequester>()
 val last=mutableMapOf<String,String>()
 fun modifier(route:String,key:String)=Modifier.focusRequester(requests.getOrPut("$route::$key") {FocusRequester()}).then(if(key=="Back" && entry!=null) Modifier.focusRequester(entry!!) else Modifier)
 fun forget(route:String) {requests.keys.removeAll {it.startsWith("$route::")};last.remove(route)}
 suspend fun restore(route:String) {
  withFrameNanos {};withFrameNanos {}
  val request=requests["$route::${last[route] ?: "Back"}"] ?: requests["$route::Back"]
  runCatching {request?.requestFocus()}.onFailure {runCatching {requests["$route::Back"]?.requestFocus()}}
 }
}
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
 val rules by vm.rules.collectAsState(); val profiles by vm.profileList.collectAsState()
 val active by vm.profileManager.activeProfileId.collectAsState(); val busy by vm.busy.collectAsState(); val message by vm.message.collectAsState()
 var category by remember { mutableStateOf<SharingCategory?>(null) }; var field by remember { mutableStateOf<SharingField?>(null) }
 var copy by remember { mutableStateOf(false) }; var source by remember { mutableIntStateOf(active) }
 var targets by remember { mutableStateOf(setOf<Int>()) }; var selected by remember { mutableStateOf(setOf<String>()) }
 var preview by remember { mutableStateOf<SharingCopyPreview?>(null) }; var picker by remember { mutableStateOf<String?>(null) }
 var query by remember { mutableStateOf("") }; var search by remember { mutableStateOf(false) }
 fun back() { when {field!=null->field=null;category!=null->{category=null;query=""};query.isNotBlank()->query="";preview!=null->preview=null;copy->copy=false;else->onBack()} }
 BackHandler(enabled=allowDetailAutofocus) {if(!busy) back()}
 val route="$active:$copy:${category?.name}:${field?.id}:${preview!=null}:${query.isNotBlank()}"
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
  if(query!=lastQuery) {if(category!=null || query.isNotBlank()) {focus.last[route]="Back";listState.scrollToItem(0)};lastQuery=query}
  if(focusReview) {listState.scrollToItem(0);focus.last[route]="Review copy";focusReview=false}
  if(allowDetailAutofocus && !busy && picker==null && !search) focus.restore(route)
 }
 Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(NuvioTheme.spacing.md)) {
  SettingsDetailHeader(title=field?.label ?: category?.title ?: if(preview!=null) "Review copy" else if(copy) "Copy settings" else "Sharing & profiles",subtitle=if(copy) "Copy selected settings once. Review before applying." else "Choose who uses each setting and whether it travels to your other devices.")
  LazyColumn(Modifier.weight(1f),state=listState,verticalArrangement=Arrangement.spacedBy(NuvioTheme.spacing.md)) {
   item { SharingActionRow(focus,route,"Back",null,onClick={back()},enabled=!busy) }
   if(message!=null) item { SharingActionRow(focus,route,message!!,"Select to dismiss",onClick=vm::clearMessage) }
   when {
    preview!=null -> {
     val p=preview!!
     item { SharingActionRow(focus,route,"${p.source.name} to ${p.targets.joinToString { it.name }}","${p.fields.size} ${if(p.fields.size==1) "setting" else "settings"}. Unselected settings, history and reminders stay as they are.",onClick={}) }
     items(p.fields,key={it.id}) { f->SharingActionRow(focus,route,f.label,f.category.title,onClick={preview=null;category=f.category;query=""},key=f.id) }
     item { SharingActionRow(focus,route,"Apply copy",null,onClick={vm.run {apply(p);preview=null;copy=false;selected=emptySet()}},enabled=!busy) }
    }
    field!=null -> {
     val f=field!!
     item { SettingsGroupCard {
      if(f.ownerManaged) SharingActionRow(focus,route,"Managed separately",f.deviceOnly,onClick={},enabled=false)
      else {
       SharingActionRow(focus,route,"Use this setting for",if(!f.profiled) "Already applies to every profile on this device." else "All profiles use a shared default. Profiles that choose This profile keep an override.",value=if(!f.profiled || rules.scope(f,active)==SharingScope.ALL_PROFILES) "All profiles" else "This profile",onClick={picker="scope"},enabled=f.profiled && !busy)
       if(f.deviceOnly!=null) SharingActionRow(focus,route,"Kept on this device",f.deviceOnly,onClick={},enabled=false) else SharingToggleRow(focus,route,"Sync devices",if(f.performance) "Off by default: can affect speed, memory, storage or device compatibility." else "Share this preference with the same profile on your other devices.",rules.canSync(f,active),{vm.run {setSync(f,!rules.canSync(f,active))}},enabled=!busy)
      }
     } }
    }
    category!=null || query.isNotBlank() -> {
     item {SharingActionRow(focus,route,"Search settings",null,value=query.takeIf {it.isNotBlank()},onClick={search=true})}
     val rows=SharingCatalog.fields.filter {(category==null || it.category==category) && (query.isBlank() || (it.label+" "+it.section).contains(query,true)) && (!copy || it.canCopy)}
     items(rows,key={it.id}) {f->
      if(copy) SharingToggleRow(focus,route,f.label,f.section,f.id in selected,{selected=if(f.id in selected) selected-f.id else selected+f.id},enabled=!busy,key=f.id)
      else SharingActionRow(focus,route,f.label,f.section,value=if(f.ownerManaged) "Managed separately" else if(f.deviceOnly!=null) "Device only" else (if(rules.scope(f,active)==SharingScope.ALL_PROFILES) "All profiles" else "This profile")+" / "+if(rules.canSync(f,active)) "Sync on" else "Sync off",onClick={field=f},key=f.id)
     }
     if(copy) item {SharingActionRow(focus,route,"Done selecting","${selected.size} selected",onClick={category=null;query="";focusReview=selected.isNotEmpty() && targets.isNotEmpty()})}
    }
    else -> {
     if(copy) item {SettingsGroupCard {
      SharingActionRow(focus,route,"Copy from",null,value=profiles.firstOrNull {it.id==source}?.name ?: "Main profile",onClick={picker="source"},enabled=!busy)
      SharingActionRow(focus,route,"Copy to",null,value=profiles.filter {it.id in targets}.joinToString {it.name}.ifEmpty {"Choose profiles"},onClick={picker="targets"},enabled=!busy)
     }}
     else item {SettingsGroupCard {
      SharingActionRow(focus,route,"Copy settings","Make a one-time copy to another profile.",onClick={copy=true},enabled=active==1 && !busy)
      SharingActionRow(focus,route,"Search settings","Find a setting by name.",onClick={search=true})
     }}
     if(copy) item {SharingActionRow(focus,route,"Review copy","${selected.size} ${if(selected.size==1) "setting" else "settings"} selected",onClick={vm.run(mutates=false) {preview=copier.preview(source,targets,selected.mapNotNull(SharingCatalog.byId::get),SharingPolicy.current)}},enabled=!busy && selected.isNotEmpty() && targets.isNotEmpty())}
     items(SharingCategory.entries.filter {c->SharingCatalog.fields.any {it.category==c && (!copy || it.canCopy)}},key={it.name}) {c->
      val count=SharingCatalog.fields.count {it.category==c && (!copy || it.id in selected)}
      SharingActionRow(focus,route,c.title,if(copy) "$count selected" else if(count==1) "1 setting" else "$count settings",onClick={category=c})
     }
    }
   }
  }
 }
 when(picker) {
  "scope"->field?.let {f->SettingsSingleChoiceDialog("Use this setting for",SharingScope.entries.filter {it==SharingScope.THIS_PROFILE || active==1 || f.id in rules.allProfiles}.map {SettingsPickerOption(it,if(it==SharingScope.THIS_PROFILE) "This profile" else "All profiles")},rules.scope(f,active),{value->picker=null;vm.run {setScope(f,value)}},{picker=null})}
  "source"->SettingsSingleChoiceDialog("Copy from",profiles.map {SettingsPickerOption(it.id,it.name)},source,{source=it;targets=targets-it;picker=null},{picker=null})
  "targets"->SettingsMultiChoiceDialog("Copy to",profiles.filter {it.id!=source}.map {SettingsPickerOption(it.id,it.name)},targets.toList(),{targets=it.toSet();picker=null},{picker=null})
 }
 if(search) com.nuvio.tv.livetv.ui.TextInputDialog(title="Search settings",initial=query,hint="Setting name",confirmLabel="Search",onConfirm={query=it;search=false},onDismiss={search=false})
}
