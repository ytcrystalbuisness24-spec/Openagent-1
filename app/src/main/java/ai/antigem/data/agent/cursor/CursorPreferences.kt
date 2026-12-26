package ai.antigem.data.agent.cursor

import android.content.Context

/** Local preferences for the Cursor coding agent. */
class CursorPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var selectedModelId: String
        get() = prefs.getString(KEY_MODEL, "auto").orEmpty().ifBlank { "auto" }
        set(value) {
            prefs.edit().putString(KEY_MODEL, value.trim().ifBlank { "auto" }).apply()
        }

    companion object {
        private const val PREFS = "cursor_agent_prefs"
        private const val KEY_MODEL = "selected_model"
    }
}
