package com.nuvio.tv.settings.sharing
import kotlinx.serialization.json.*
/** The shared Home catalogue transport also respects the same per-setting policy. */
internal object SharingHomeTransfer {
 private fun allowed(key:String,profile:Int):Boolean {
  val fields=SharingCatalog.byOwner["profile:layout_settings"].orEmpty().filter { it.key==key }
  return fields.all { !SharingPolicy.current.isManaged(it,profile) && SharingPolicy.current.canSync(it,profile) }
 }
 fun mask(view:JsonObject,from:JsonObject,profile:Int):JsonObject {
  val out=view.toMutableMap()
  if(!allowed("hide_unreleased_content",profile)) { if("hide_unreleased_content" in from) out["hide_unreleased_content"]=from.getValue("hide_unreleased_content") else out.remove("hide_unreleased_content") }
  val columns=mapOf("home_catalog_order_keys" to "order","disabled_home_catalog_keys" to "enabled","custom_catalog_titles" to "custom_title")
  val blocked=columns.filterKeys { !allowed(it,profile) }.values.toSet()
  if(blocked.size==columns.size) { if("items" in from) out["items"]=from.getValue("items") else out.remove("items") }
  else if(blocked.isNotEmpty()) {
   fun id(item:JsonObject)=listOf("addon_id","type","catalog_id","collection_id").joinToString("|") { item[it]?.toString().orEmpty() }
   val old=(from["items"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().associateBy(::id)
   val incoming=(view["items"] as? JsonArray).orEmpty()
   out["items"]=JsonArray(incoming.map { value ->
    val item=value as? JsonObject ?: return@map value
    val prior=old[id(item)]
    JsonObject(item.toMutableMap().apply { for(key in blocked) if(prior?.containsKey(key)==true) put(key,prior.getValue(key)) else remove(key) })
   })
  }
  return JsonObject(out)
 }
}
