// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.tts

import android.content.SharedPreferences

/**
 * Abstração leve de armazenamento chave-valor para persistir o vínculo entre `dictionaryId` e
 * `voice.name` sem alterar o schema do banco Room.
 */
interface TtsVoicePreferences {
    fun getVoiceName(dictionaryId: Long): String?
    fun setVoiceName(dictionaryId: Long, voiceName: String?)
    fun clearVoiceForDictionary(dictionaryId: Long)
    fun getAllSavedVoices(): Map<Long, String>

    companion object {
        const val KEY_PREFIX = "tts_voice_"

        fun keyForDictionary(dictionaryId: Long): String = "$KEY_PREFIX$dictionaryId"
    }
}

class SharedPreferencesTtsVoicePreferences(
    private val prefs: SharedPreferences?
) : TtsVoicePreferences {

    override fun getVoiceName(dictionaryId: Long): String? {
        return prefs
            ?.getString(TtsVoicePreferences.keyForDictionary(dictionaryId), null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    override fun setVoiceName(dictionaryId: Long, voiceName: String?) {
        val editor = prefs?.edit() ?: return
        val key = TtsVoicePreferences.keyForDictionary(dictionaryId)
        val cleaned = voiceName?.trim()?.takeIf { it.isNotEmpty() }
        if (cleaned == null) {
            editor.remove(key)
        } else {
            editor.putString(key, cleaned)
        }
        editor.apply()
    }

    override fun clearVoiceForDictionary(dictionaryId: Long) {
        prefs?.edit()
            ?.remove(TtsVoicePreferences.keyForDictionary(dictionaryId))
            ?.apply()
    }

    override fun getAllSavedVoices(): Map<Long, String> {
        val entries = prefs?.all ?: return emptyMap()
        val result = LinkedHashMap<Long, String>()
        for ((key, value) in entries) {
            if (!key.startsWith(TtsVoicePreferences.KEY_PREFIX)) continue
            val dictId = key.removePrefix(TtsVoicePreferences.KEY_PREFIX).toLongOrNull() ?: continue
            val voiceName = (value as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            result[dictId] = voiceName
        }
        return result
    }
}
