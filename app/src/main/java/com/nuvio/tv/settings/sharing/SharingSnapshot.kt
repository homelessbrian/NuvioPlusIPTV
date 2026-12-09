package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*

/** Field-level access to an owner's typed values, including JSON-backed settings sections. */
internal object SharingSnapshot {
    fun read(root:JsonElement?,field:SharingField):JsonElement?=readMany(root,listOf(field))[field.id]
    fun readMany(root:JsonElement?,fields:List<SharingField>):Map<String,JsonElement> {
        if(root==null || fields.isEmpty()) return emptyMap()
        if(fields.first().path.isEmpty()) return fields.associate { it.id to root }
        val entry=root.jsonObject
        require(entry["t"]?.jsonPrimitive?.content=="str") { "The saved settings have an unexpected type." }
        val text=entry["v"]?.jsonPrimitive?.content.orEmpty()
        val tree=if(text.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(text).jsonObject
        return fields.mapNotNull { field -> SharingJson.read(tree,field.path)?.let { field.id to JsonObject(mapOf("t" to JsonPrimitive("json"),"v" to it)) } }.toMap()
    }
    fun patch(root: JsonElement?, fields: List<SharingField>, values: Map<String, JsonElement>): JsonElement? {
        require(fields.isNotEmpty())
        if (fields.first().path.isEmpty()) {
            require(fields.size == 1)
            return values[fields.single().id]
        }
        val text = (root as? JsonObject)?.get("v")?.jsonPrimitive?.content.orEmpty()
        var tree = if (text.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(text).jsonObject
        for (field in fields) {
            val value = values[field.id] as? JsonObject
            require(value == null || value["t"]?.jsonPrimitive?.content == "json")
            tree = SharingJson.patch(tree, field.path, value?.get("v"))
        }
        return if (tree.isEmpty()) null else JsonObject(mapOf("t" to JsonPrimitive("str"), "v" to JsonPrimitive(tree.toString())))
    }
    fun valid(value: JsonElement): Boolean {
        val entry = value as? JsonObject ?: return false
        val v = entry["v"] ?: return false
        return when ((entry["t"] as? JsonPrimitive)?.content) {
            "b" -> v is JsonPrimitive && !v.isString && v.booleanOrNull != null
            "i" -> v is JsonPrimitive && !v.isString && v.intOrNull != null
            "l" -> v is JsonPrimitive && !v.isString && v.longOrNull != null
            "f", "d" -> v is JsonPrimitive && !v.isString && v.doubleOrNull?.isFinite() == true
            "str" -> v is JsonPrimitive && v.isString
            "s" -> v is JsonArray && v.all { it is JsonPrimitive && it.isString }
            "json" -> true
            else -> false
        }
    }
}
