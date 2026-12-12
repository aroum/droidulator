package com.cardputer.cardulator

import android.content.Context

internal class CalculatorRepository(private val context: Context, private val session: CalculatorSession) {
    private val storage = UserDataStorage(context)
    private val plotStorage = PlotStateStorage(context)

    fun savePlot() = plotStorage.save(session.engine.nativeGetPlotLines(), session.engine.nativeGetPlotLimits())
    fun restorePlot() = plotStorage.restore(session.engine)
    private val userScripts get() = session.userScripts

    fun save(
        scripts: List<Pair<String, String>>, pending: ReplDisplayItem? = null,
        command: String? = null, scriptName: String? = null
    ) {
        try {
            if (session.storageLoadFailed) return
            val commands = session.replHistory.toMutableList()
            if (command != null && commands.lastOrNull() != command) commands.add(command)
            val display = session.replDisplayItems.toMutableList()
            if (pending != null) display.add(if (scriptName != null && !pending.isError)
                ReplDisplayItem("", context.getString(R.string.script_output_entry, scriptName, pending.rawOutput),
                    false, isRawText = true) else pending)
            storage.write(CalculatorStateCodec.encode(CalculatorStateCodec.capture(
                session.engine, scripts, commands, display, session.inputDraft)).toString())
        } catch (error: Exception) {
            android.util.Log.e("Droidulator", "Unable to save session", error)
        }
    }

    private fun parseStoredNumber(text: String): Double = when (text.trim().lowercase()) {
        "nan", "+nan", "-nan" -> Double.NaN
        "inf", "+inf", "infinity", "+infinity" -> Double.POSITIVE_INFINITY
        "-inf", "-infinity" -> Double.NEGATIVE_INFINITY
        else -> text.trim().toDouble()
    }

    private fun restoreStoredVariable(line: String, isConstant: Boolean) {
        val parts = line.split("=", limit = 2)
        require(parts.size == 2) { "Invalid saved variable" }
        val name = parts[0].trim()
        val value = parts[1].trim()
        if (!isConstant && value.startsWith("[") && value.endsWith("]")) {
            val body = value.substring(1, value.length - 1).trim()
            val values = if (body.isEmpty()) doubleArrayOf() else body.split(",").map(::parseStoredNumber).toDoubleArray()
            session.engine.nativeRestoreArray(name, values)
        } else {
            session.engine.nativeRestoreScalar(name, parseStoredNumber(value), isConstant)
        }
    }

    fun load(restoreEngine: Boolean, onError: () -> Unit) {
        try {
            val contents = storage.read() ?: return
            val json = org.json.JSONObject(contents)
            if (json.has("stateVersion")) {
                val state = CalculatorStateCodec.decode(json)
                if (restoreEngine) CalculatorStateCodec.install(session.engine, state)
                userScripts.clear(); userScripts.addAll(state.scripts)
                session.replHistory.clear(); session.replHistory.addAll(state.commands)
                session.replDisplayItems.clear(); session.replDisplayItems.addAll(state.display)
                session.inputDraft = state.inputDraft
                return
            }

            val functions = json.optJSONArray("scriptFunctions")
            if (restoreEngine && functions != null) {
                for (i in 0 until functions.length()) {
                    val fields = functions.getJSONArray(i)
                    session.engine.nativeRestoreScriptFunction(Array(fields.length()) { fields.getString(it) })
                }
            }

            // Restore variables
            if (restoreEngine && json.has("variables")) {
                val varsArray = json.getJSONArray("variables")
                for (i in 0 until varsArray.length()) {
                    val line = varsArray.getString(i)
                    restoreStoredVariable(line, false)
                }
            }

            // Restore formulas
            if (restoreEngine && json.has("formulas")) {
                val formulasArray = json.getJSONArray("formulas")
                for (i in 0 until formulasArray.length()) {
                    val line = formulasArray.getString(i)
                    session.engine.nativeEvaluate(line)
                }
            }

            // Restore constants
            if (restoreEngine && json.has("constants")) {
                val constsArray = json.getJSONArray("constants")
                for (i in 0 until constsArray.length()) {
                    val line = constsArray.getString(i)
                    restoreStoredVariable(line, true)
                }
            }

            // Restore scripts
            if (json.has("scripts")) {
                val scriptsArray = json.getJSONArray("scripts")
                userScripts.clear()
                for (i in 0 until scriptsArray.length()) {
                    val obj = scriptsArray.getJSONObject(i)
                    val originalName = obj.getString("name")
                    var name = originalName
                    var suffix = 2
                    while (userScripts.any { it.first == name }) name = "${originalName}_${suffix++}"
                    val code = obj.getString("code")
                    userScripts.add(Pair(name, code))
                    // Register each script so run(name) can find it
                    session.engine.nativeRegisterScript(name, code)
                }
            }
        } catch (e: Exception) {
            session.storageLoadFailed = true
            android.util.Log.e("Droidulator", "Unable to load saved data", e)
            onError()
        }
    }
}
