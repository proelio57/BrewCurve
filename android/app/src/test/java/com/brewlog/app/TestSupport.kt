package com.brewlog.app

import android.content.SharedPreferences
import com.brewlog.app.analysis.AdviceNet
import com.brewlog.app.domain.Lang
import com.brewlog.app.domain.Recipe
import com.brewlog.app.domain.RecipeLibrary
import com.brewlog.app.scale.ScaleCommands
import java.io.File

/** The weights and the English words of the brew tips, as the app loads them when it starts. */
fun loadAdvice() {
    AdviceNet.load(File("../../Shared/advice.json").readText())
    loadLanguage("en")
}

fun loadLanguage(language: String) = Lang.load(language) { File("../../Shared/lang/$it.json").readText() }

/** The recipes the app ships with. */
fun bundledRecipes(): List<Recipe> = RecipeLibrary.parse(File("../../Shared/recipes.json").readText())

/** Notes what it is told to do. */
class FakeScale(override var isReady: Boolean = true) : ScaleCommands {
    val commands = mutableListOf<String>()
    override fun tare() { commands += "tare" }
    override fun prepareForBrew(recipe: Recipe) { commands += "prepare" }
    override fun prepareForDosing(dose: Double) { commands += "dose" }
    override fun dosingFinished() { commands += "doseDone" }
    override fun brewStarted() { commands += "start" }
    override fun brewFinished() { commands += "stop" }
}

/** Settings kept in memory. */
class FakeSharedPreferences : SharedPreferences {
    private val data = mutableMapOf<String, Any?>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> value(key: String, default: T): T = data[key] as T? ?: default

    override fun getAll(): MutableMap<String, *> = data
    override fun getString(key: String, defValue: String?) = value(key, defValue)
    override fun getStringSet(key: String, defValues: Set<String>?) = value(key, defValues)
    override fun getInt(key: String, defValue: Int) = value(key, defValue)
    override fun getLong(key: String, defValue: Long) = value(key, defValue)
    override fun getFloat(key: String, defValue: Float) = value(key, defValue)
    override fun getBoolean(key: String, defValue: Boolean) = value(key, defValue)
    override fun contains(key: String) = key in data
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit() = object : SharedPreferences.Editor {
        private val pending = mutableListOf<() -> Unit>()
        private fun later(change: () -> Unit): SharedPreferences.Editor { pending += change; return this }

        override fun putString(key: String, value: String?) = later { data[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = later { data[key] = values }
        override fun putInt(key: String, value: Int) = later { data[key] = value }
        override fun putLong(key: String, value: Long) = later { data[key] = value }
        override fun putFloat(key: String, value: Float) = later { data[key] = value }
        override fun putBoolean(key: String, value: Boolean) = later { data[key] = value }
        override fun remove(key: String) = later { data.remove(key) }
        override fun clear() = later { data.clear() }
        override fun apply() { pending.forEach { it() }; pending.clear() }
        override fun commit(): Boolean { apply(); return true }
    }
}
