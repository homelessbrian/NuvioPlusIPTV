package com.nuvio.tv.settings.sharing
import kotlinx.serialization.json.*
/** Deliberate backups include local choices; automatic sync never applies this document. */
internal object SharingBackup {
 const val KEY="settings_sharing_device_v1"
 fun encode(values:JsonObject):JsonObject=buildJsonObject {
  put("t","str");put("v",buildJsonObject {put("version",1);put("policy",Json.parseToJsonElement(SharingPolicy.current.encode()));put("values",values)}.toString())
 }
 fun decode(data:JsonObject):Pair<SharingRules,JsonObject>? {
  val item=data[KEY] as? JsonObject ?: return null
  require(item["t"]==JsonPrimitive("str"))
  val text=item.getValue("v").jsonPrimitive.content
  require(text.length<=16*1024*1024) {"The settings backup is too large."}
  val root=Json.parseToJsonElement(text).jsonObject
  require(root["version"]?.jsonPrimitive?.intOrNull==1)
  require(root.getValue("policy").jsonObject["version"]?.jsonPrimitive?.intOrNull==1)
  return SharingRules.decode(root.getValue("policy").toString()) to root.getValue("values").jsonObject
 }
}
