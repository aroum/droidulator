package com.cardputer.cardulator

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CalculatorStateCodecTest {
    private fun sample() = CalculatorStateCodec.State(
        listOf(NativeValue("a", 1.0 / 7, null), NativeValue("array", 0.0, doubleArrayOf(-0.0, Double.NaN, Double.POSITIVE_INFINITY))),
        listOf(NativeValue("MY_CONST", 12.5, null)), listOf(NativeFormula("f", arrayOf("x"), "x+1")),
        listOf(arrayOf("foo", "1", "x", "return x+1")), listOf("Nerd \uf07c" to "print(42)"),
        9001L, doubleArrayOf(1.0 / 7, 2.5), listOf("a=999", "foo(1)"),
        listOf(ReplDisplayItem("1/7", "e9001 = 0.142857", false, true, 1.0 / 7),
            ReplDisplayItem("array", "[0, NaN, Infinity]", false, arrayValues = doubleArrayOf(-0.0, Double.NaN, Double.POSITIVE_INFINITY))),
        arrayOf(NativePlotLine(doubleArrayOf(0.0, 1.0), doubleArrayOf(Double.NaN, 1.0), 123, "-")),
        doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0), false, "sin("
    )

    @Test fun roundTripPreservesPrecisionArraysHistoryFunctionsAndPlot() {
        val original = sample()
        val restored = CalculatorStateCodec.decode(JSONObject(CalculatorStateCodec.encode(original).toString()))
        assertEquals(original.variables[0].scalar.toBits(), restored.variables[0].scalar.toBits())
        assertArrayEquals(original.variables[1].elements, restored.variables[1].elements, 0.0)
        assertEquals(original.firstHistory, restored.firstHistory)
        assertArrayEquals(original.history, restored.history, 0.0)
        assertEquals(original.commands, restored.commands)
        assertArrayEquals(original.functions[0], restored.functions[0])
        assertEquals(original.scripts, restored.scripts)
        assertEquals(original.display[0], restored.display[0])
        assertArrayEquals(original.display[1].arrayValues, restored.display[1].arrayValues, 0.0)
        assertArrayEquals(original.plots[0].y, restored.plots[0].y, 0.0)
        assertArrayEquals(original.limits, restored.limits, 0.0)
        assertFalse(restored.degrees)
        assertEquals("sin(", restored.inputDraft)
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsUnknownVersion() {
        CalculatorStateCodec.decode(CalculatorStateCodec.encode(sample()).put("stateVersion", 99))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidFunctionParameterCount() {
        val json = CalculatorStateCodec.encode(sample())
        json.put("functions", JSONArray().put(JSONArray(listOf("foo", "999", "x"))))
        CalculatorStateCodec.decode(json)
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsHistoryBeyondEngineCapacity() {
        val json = CalculatorStateCodec.encode(sample()).put("history", JSONArray((1..129).map { it.toString() }))
        CalculatorStateCodec.decode(json)
    }
}
