package com.nuvio.tv.settings.sharing
import androidx.datastore.preferences.core.*
import kotlinx.serialization.json.*
/** Typed DataStore writes shared by the scoped view and the registered native owners. */
internal object SharingPreferenceValues {
    fun put(prefs: MutablePreferences, key: String, value: JsonElement?) {
            if (value == null) { prefs.remove(stringPreferencesKey(key)); return }
            require(SharingSnapshot.valid(value))
            val obj = value.jsonObject; val v = obj.getValue("v")
            when (obj.getValue("t").jsonPrimitive.content) {
                "b" -> prefs[booleanPreferencesKey(key)] = v.jsonPrimitive.boolean
                "i" -> prefs[intPreferencesKey(key)] = v.jsonPrimitive.int
                "l" -> prefs[longPreferencesKey(key)] = v.jsonPrimitive.long
                "f" -> prefs[floatPreferencesKey(key)] = v.jsonPrimitive.float
                "d" -> prefs[doublePreferencesKey(key)] = v.jsonPrimitive.double
                "str" -> prefs[stringPreferencesKey(key)] = v.jsonPrimitive.content
                "s" -> prefs[stringSetPreferencesKey(key)] = v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                else -> error("Unsupported raw setting")
            }
        }
}
