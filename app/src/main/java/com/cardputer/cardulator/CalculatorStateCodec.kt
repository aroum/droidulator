package com.cardputer.cardulator

import org.json.JSONArray
import org.json.JSONObject

/** Typed snapshots never replay commands, scripts, history or assignment expressions. */
internal object CalculatorStateCodec {
    data class State(
        val variables: List<NativeValue>, val constants: List<NativeValue>, val formulas: List<NativeFormula>,
        val functions: List<Array<String>>, val scripts: List<Pair<String, String>>,
        val firstHistory: Long, val history: DoubleArray, val commands: List<String>,
        val display: List<ReplDisplayItem>, val plots: Array<NativePlotLine>, val limits: DoubleArray,
        val degrees: Boolean, val inputDraft: String = ""
    )
    private val HISTORY = Regex("e[0-9]+")
    private val NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private const val TEXT_LIMIT = 1024 * 1024

    fun capture(engine: CardulatorEngine, scripts: List<Pair<String, String>>, commands: List<String>, display: List<ReplDisplayItem>, inputDraft: String = ""): State {
        val values = engine.nativeValues(false)
        val history = values.filter { HISTORY.matches(it.name) }
        return State(values.filterNot { HISTORY.matches(it.name) },
            engine.nativeValues(true).filterNot { it.name == "pi" || it.name == "e" },
            engine.nativeFormulas().toList(), engine.nativeGetScriptFunctions().toList(), scripts,
            history.firstOrNull()?.name?.drop(1)?.toLong() ?: 1, history.map { it.scalar }.toDoubleArray(),
            commands.takeLast(500), display.takeLast(500), engine.nativeGetPlotLines(), engine.nativeGetPlotLimits(),
            engine.nativeGetDegRad(), inputDraft)
    }

    private fun numbers(values: DoubleArray) = JSONArray(values.map(Double::toString))
    private fun numbers(json: JSONArray, limit: Int): DoubleArray {
        require(json.length() <= limit)
        return DoubleArray(json.length()) { json.getString(it).toDouble() }
    }
    private fun text(json: JSONObject, key: String): String = json.getString(key).also { require(it.length <= TEXT_LIMIT) }
    private fun <T> rows(json: JSONArray, limit: Int, read: (JSONObject) -> T): List<T> {
        require(json.length() <= limit)
        return (0 until json.length()).map { read(json.getJSONObject(it)) }
    }

    fun encode(state: State): JSONObject {
        fun values(entries: List<NativeValue>) = JSONArray(entries.map { value ->
            JSONObject().put("name", value.name).put("scalar", value.scalar.toString()).apply {
                value.elements?.let { put("elements", numbers(it)) }
            }
        })
        return JSONObject().put("stateVersion", 1)
            .put("variables", values(state.variables)).put("constants", values(state.constants))
            .put("formulas", JSONArray(state.formulas.map { JSONObject().put("name", it.name).put("parameters", JSONArray(it.parameters.toList())).put("body", it.body) }))
            .put("functions", JSONArray(state.functions.map { JSONArray(it.toList()) }))
            .put("scripts", JSONArray(state.scripts.map { JSONObject().put("name", it.first).put("code", it.second) }))
            .put("firstHistory", state.firstHistory).put("history", numbers(state.history))
            .put("commands", JSONArray(state.commands))
            .put("display", JSONArray(state.display.map {
                JSONObject().put("input", it.input).put("output", it.rawOutput).put("error", it.isError)
                    .put("hasNum", it.hasNum).put("value", it.numVal.toString()).put("prefix", it.prefix)
                    .put("suffix", it.suffix).put("raw", it.isRawText).apply {
                        it.arrayValues?.let { values -> put("array", numbers(values)) }
                    }
            }))
            .put("plots", JSONArray(state.plots.map { JSONObject().put("x", numbers(it.x)).put("y", numbers(it.y)).put("color", it.color).put("style", it.linestyle) }))
            .put("limits", numbers(state.limits)).put("degrees", state.degrees).put("inputDraft", state.inputDraft)
    }

    fun decode(json: JSONObject): State {
        require(json.getInt("stateVersion") == 1)
        fun values(key: String) = rows(json.getJSONArray(key), 10000) {
            NativeValue(text(it, "name").also { name -> require(name.isNotEmpty() && name.length <= 512 && !HISTORY.matches(name)) },
                it.getString("scalar").toDouble(), it.optJSONArray("elements")?.let { a -> numbers(a, 100000) })
        }.also { require(it.map { v -> v.name }.distinct().size == it.size) }
        val formulas = rows(json.getJSONArray("formulas"), 10000) {
            val parameters = it.getJSONArray("parameters"); require(parameters.length() <= 256)
            NativeFormula(text(it, "name").also { name -> require(NAME.matches(name)) },
                Array(parameters.length()) { n -> parameters.getString(n).also { name -> require(NAME.matches(name)) } }, text(it, "body"))
        }
        val functions = json.getJSONArray("functions"); require(functions.length() <= 10000)
        val scripts = rows(json.getJSONArray("scripts"), 1000) { text(it, "name") to text(it, "code") }
        require(scripts.map { it.first }.distinct().size == scripts.size && scripts.all { it.first.isNotEmpty() })
        val commands = json.getJSONArray("commands"); require(commands.length() <= 500)
        val plots = rows(json.getJSONArray("plots"), 4) {
            NativePlotLine(numbers(it.getJSONArray("x"), 100000), numbers(it.getJSONArray("y"), 100000), it.getInt("color"), text(it, "style")).also { p ->
                require(p.x.size == p.y.size && p.linestyle.length <= 32)
            }
        }.toTypedArray()
        val limits = numbers(json.getJSONArray("limits"), 7); require(limits.size == 7 && limits.all(Double::isFinite))
        val history = numbers(json.getJSONArray("history"), 128)
        val first = json.getLong("firstHistory"); require(first > 0 && first <= Long.MAX_VALUE - history.size)
        return State(values("variables"), values("constants"), formulas,
            (0 until functions.length()).map { n ->
                val fields = functions.getJSONArray(n); require(fields.length() in 2..10002)
                Array(fields.length()) { fields.getString(it).also { value -> require(value.length <= TEXT_LIMIT) } }
                    .also {
                        require(NAME.matches(it[0]))
                        val count = it[1].toInt(); require(count in 0..256 && count <= it.size - 2)
                        val parameters = it.slice(2 until 2 + count)
                        require(parameters.all(NAME::matches) && parameters.distinct().size == count)
                    }
            }, scripts, first, history,
            (0 until commands.length()).map { commands.getString(it).also { command -> require(command.length <= TEXT_LIMIT) } },
            rows(json.getJSONArray("display"), 500) {
                ReplDisplayItem(text(it, "input"), text(it, "output"), it.getBoolean("error"), it.getBoolean("hasNum"),
                    it.getString("value").toDouble(), text(it, "prefix"), text(it, "suffix"),
                    it.optJSONArray("array")?.let { a -> numbers(a, 100000) }, it.getBoolean("raw"))
            }, plots, limits, json.getBoolean("degrees"), json.optString("inputDraft", "").also { require(it.length <= TEXT_LIMIT) })
    }

    fun install(engine: CardulatorEngine, state: State) {
        state.functions.forEach(engine::nativeRestoreScriptFunction)
        state.constants.forEach { require(it.elements == null); engine.nativeRestoreScalar(it.name, it.scalar, true) }
        state.variables.forEach { value -> value.elements?.let { engine.nativeRestoreArray(value.name, it) }
            ?: engine.nativeRestoreScalar(value.name, value.scalar, false) }
        state.formulas.forEach { require(engine.nativeEvaluateDetailed(it.expression)[0] == "ok") { "Invalid formula" } }
        require(engine.nativeFormulas().size == state.formulas.size)
        require(engine.nativeGetScriptFunctions().size == state.functions.size)
        require(engine.nativeValues(false).filterNot { HISTORY.matches(it.name) }.map { it.name }.toSet() == state.variables.map { it.name }.toSet())
        require(engine.nativeValues(true).filterNot { it.name == "pi" || it.name == "e" }.map { it.name }.toSet() == state.constants.map { it.name }.toSet())
        state.scripts.forEach { engine.nativeRegisterScript(it.first, it.second) }
        engine.nativeRestoreHistory(state.firstHistory, state.history)
        engine.nativeRestorePlot(state.plots, state.limits)
        engine.nativeSetDegRad(state.degrees)
    }
}
