package com.cardputer.cardulator

import io.github.aroum.android.common.FileDigests
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onData
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.RootMatchers.isPlatformPopup
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.hamcrest.Matchers.anything
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** These fixtures deliberately reset data and must only run on disposable emulators. */
@RunWith(AndroidJUnit4::class)
class AndroidRegressionTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun launchCleanEmulatorApp() {
        check(InstrumentationRegistry.getArguments().getString("ephemeralDevice") == "true")
        check(Build.HARDWARE in listOf("ranchu", "goldfish") || Build.FINGERPRINT.contains("generic"))
        for (name in listOf("user_data.json", "plot_state.bin"))
            for (suffix in listOf("", ".bak", ".new")) File(context.filesDir, name + suffix).delete()
        File(context.filesDir, "fonts").deleteRecursively()
        android.util.AtomicFile(File(context.filesDir, "custom_font.sfnt")).delete()
        context.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE).edit().clear()
            .putBoolean("hide_welcome", true).putBoolean("enter_send_mode", true).commit()
        launch()
    }

    @After fun closeActivity() {
        if (::scenario.isInitialized) scenario.close()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        await("startup") { activity { session(it).initialized && it.findViewById<View>(R.id.main_root).visibility == View.VISIBLE } }
    }

    private fun session(activity: MainActivity) = ViewModelProvider(activity)[CalculatorSession::class.java]

    private fun <T> activity(block: (MainActivity) -> T): T {
        val value = AtomicReference<T>()
        scenario.onActivity { value.set(block(it)) }
        return value.get()
    }

    private fun <T> engine(operation: CardulatorEngine.() -> T): T {
        val completed = CountDownLatch(1)
        val value = AtomicReference<Result<T>>()
        activity { session(it).compute(operation) { result -> value.set(result); completed.countDown() } }
        assertTrue("engine operation timed out", completed.await(30, TimeUnit.SECONDS))
        return value.get().getOrThrow()
    }

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        fail("Timed out waiting for $description")
    }

    private fun awaitView(description: String, action: () -> Unit) {
        await(description) {
            try {
                action()
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun selectSpinner(id: Int, position: Int) {
        if (activity { it.findViewById<Spinner>(id).selectedItemPosition } != position) {
            onView(withId(id)).perform(click())
            onData(anything()).inRoot(isPlatformPopup()).atPosition(position).perform(click())
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        await("spinner $id selected item $position") {
            activity { it.findViewById<Spinner>(id).selectedItemPosition == position }
        }
    }

    private fun selectTab(position: Int) {
        selectSpinner(R.id.spinner_tabs, position)
        await("selected tab content $position") {
            activity { screen ->
                val content = when (position) {
                    0 -> R.id.scroll_view
                    5 -> R.id.plot_view
                    6 -> R.id.scroll_settings
                    else -> R.id.scroll_items
                }
                screen.findViewById<View>(content).isShown
            }
        }
    }

    private fun submit(expression: String) {
        selectTab(0)
        activity {
            it.findViewById<EditText>(R.id.et_input).apply {
                setText(expression)
                onEditorAction(EditorInfo.IME_ACTION_SEND)
            }
        }
        engine { Unit } // Queue barrier: command execution, persistence and its UI callback precede this result.
    }

    private fun output() = activity { it.findViewById<TextView>(R.id.tv_output).text.toString() }

    @Test fun androidJniCorpusAndErrorRecovery() {
        engine {
            for ((expression, expected) in listOf("3!+4!" to 30.0, "(2+1)!*2!" to 12.0,
                "2 xor 3" to 0.0, "4k70" to 4700.0, "4k75" to 4750.0, "1k50" to 1500.0,
                "200+10%" to 220.0, "round(2.65,1)" to 2.7)) {
                assertEquals(expression, "ok", nativeEvaluateDetailed(expression)[0])
                assertEquals(expression, expected, nativeGetLastNumericVal(), 1e-12)
            }
            nativeEvaluate("emulator_mix(a,b)=a+b")
            assertEquals("ok", nativeEvaluateDetailed("emulator_mix([1,2],3)")[0])
            assertArrayEquals(doubleArrayOf(4.0, 5.0), nativeLastArray(), 0.0)
            for (invalid in listOf("[1,]", "1:0:3", "if([1],2,3)", "unknown_call(1)", "1/0")) {
                assertEquals(invalid, "error", nativeEvaluateDetailed(invalid)[0])
                nativeEvaluate("2+2")
                assertEquals(4.0, nativeGetLastNumericVal(), 0.0)
                assertNull(nativeLastArray())
            }
            assertTrue(nativeEvaluate("print(\"Привет 😀\")").contains("Привет 😀"))
            assertEquals("ok", nativeEvaluateDetailed("conv(1, \"km\", \"m\")")[0])
            assertEquals(1000.0, nativeGetLastNumericVal(), 1e-9)
        }
    }

    @Test fun precisionRoundTripAndRotationKeepFullResult() {
        submit("1/7")
        await("initial REPL result") { output().contains("0.142857") }
        selectSpinner(R.id.spinner_fmt_mode, 2) // FIX: zero decimal places must display zero.
        selectSpinner(R.id.spinner_fmt_prec, 0)
        await("zero precision") { output().contains("= 0\n") }
        selectSpinner(R.id.spinner_fmt_prec, 12)
        await("restored precision") { output().contains("0.142857142857") }
        val previous = activity { session(it) }
        scenario.recreate()
        await("rotation") { output().contains("0.142857142857") }
        assertSame(previous, activity { session(it) })
    }

    @Test fun scriptDraftRunSaveRenameAndDelete() {
        selectTab(1)
        activity { it.findViewById<View>(R.id.btn_add_item).performClick() }
        awaitView("script editor opened") { onView(withId(R.id.et_script_name)).check(matches(isDisplayed())) }
        onView(withId(R.id.et_script_name)).perform(replaceText("emulator_case"), closeSoftKeyboard())
        onView(withId(R.id.et_script_code)).perform(replaceText("print(42)"), closeSoftKeyboard())
        scenario.recreate()
        awaitView("script editor restored") { onView(withId(R.id.et_script_name)).check(matches(isDisplayed())) }
        onView(withId(R.id.et_script_name)).check(matches(withText("emulator_case")))
        onView(withId(R.id.et_script_code)).check(matches(withText("print(42)")))
        onView(withId(R.id.btn_script_run)).perform(click())
        engine { Unit }
        assertFalse(activity { session(it).userScripts.any { script -> script.first == "emulator_case" } })
        awaitView("script output dialog visible") { onView(withText(R.string.ui_text_015)).check(matches(isDisplayed())) }
        onView(withText(R.string.ui_text_015)).perform(click())
        onView(withId(R.id.btn_script_save)).perform(click())
        await("saved script") { activity { session(it).userScripts.any { script -> script.first == "emulator_case" } } }
        assertTrue(engine { nativeEvaluate("run(\"emulator_case\")") }.contains("42"))
        cardAction("emulator_case", R.string.ui_text_009)
        awaitView("script editor opened for rename") { onView(withId(R.id.et_script_name)).check(matches(isDisplayed())) }
        onView(withId(R.id.et_script_name)).perform(replaceText("fibonacci"), closeSoftKeyboard())
        onView(withId(R.id.btn_script_save)).perform(click())
        assertTrue(activity { session(it).userScripts.any { script -> script.first == "emulator_case" } })
        onView(withId(R.id.et_script_name)).perform(replaceText("emulator_renamed"), closeSoftKeyboard())
        onView(withId(R.id.btn_script_save)).perform(click())
        await("renamed script saved") { activity { session(it).userScripts.any { script -> script.first == "emulator_renamed" } } }
        cardAction("emulator_renamed", R.string.ui_text_010)
        awaitView("delete action confirmation visible") { onView(withText(R.string.action_delete)).check(matches(isDisplayed())) }
        onView(withText(R.string.action_delete)).perform(click())
        assertFalse(activity { session(it).userScripts.any { script -> script.first == "emulator_renamed" } })
    }

    private fun cardAction(name: String, description: Int) {
        activity { screen ->
            val container = screen.findViewById<ViewGroup>(R.id.items_container)
            val card = (0 until container.childCount).map { container.getChildAt(it) }
                .first { it.tag?.toString()?.startsWith("$name ") == true } as ViewGroup
            (0 until card.childCount).map { card.getChildAt(it) }
                .first { it.contentDescription == screen.getString(description) }.performClick()
        }
    }

    @Test fun helpUnitsSearchAndBack() {
        selectTab(7)
        await("Help catalogue") { activity { it.findViewById<ViewGroup>(R.id.items_container).childCount > 0 } }
        activity {
            it.findViewById<View>(R.id.search_toggle).performClick()
            it.findViewById<EditText>(R.id.search_query).setText("xor")
        }
        await("XOR help") { activity { containsLabel(it.findViewById(R.id.items_container), "xor") } }
        activity { it.findViewById<EditText>(R.id.search_query).setText("conv") }
        await("conversion help") { activity { containsLabel(it.findViewById(R.id.items_container), "conv") } }
        onView(withId(R.id.search_query)).perform(closeSoftKeyboard())
        activity { screen ->
            val container = screen.findViewById<ViewGroup>(R.id.items_container)
            (0 until container.childCount).map { container.getChildAt(it) }
                .first { it.tag?.toString()?.startsWith("conv ") == true }.performClick()
        }
        // Opening a dialog transfers focus asynchronously. Select its window explicitly,
        // otherwise Espresso can latch onto the Activity root that just lost focus.
        awaitView("conversion help dialog ready") {
            onView(withText(android.R.string.ok)).inRoot(isDialog())
                .check(matches(isCompletelyDisplayed()))
        }
        onView(withText(android.R.string.ok)).inRoot(isDialog()).perform(click())
        await("Activity focus after closing help") { activity { it.hasWindowFocus() } }
        pressBack()
        await("exit search") { activity { it.findViewById<View>(R.id.search_query).visibility != View.VISIBLE } }
        selectTab(8)
        for (query in listOf("mm", "millimeter", "milimeter")) {
            activity {
                val search = it.findViewById<EditText>(R.id.search_query)
                if (search.visibility != View.VISIBLE) it.findViewById<View>(R.id.search_toggle).performClick()
                search.setText(query)
            }
            await("Units search $query") { activity { containsLabel(it.findViewById(R.id.items_container), "mm") } }
        }
    }

    private fun containsLabel(view: View, label: String): Boolean =
        view.visibility == View.VISIBLE && ((view is TextView && view.text.toString() == label) ||
            (view is ViewGroup && (0 until view.childCount).any { containsLabel(view.getChildAt(it), label) }))

    @Test fun sessionSurvivesActivityFinishAndRelaunch() {
        submit("retained_value=42")
        submit("retained_array=[1,2,3]")
        submit("retained_formula(x)=x^2")
        submit("fn retained_fn(x) { return x+1 }")
        scenario.close()
        launch()
        engine {
            assertEquals("ok", nativeEvaluateDetailed("retained_value")[0])
            assertEquals(42.0, nativeGetLastNumericVal(), 0.0)
            nativeEvaluate("retained_array")
            assertArrayEquals(doubleArrayOf(1.0, 2.0, 3.0), nativeLastArray(), 0.0)
            nativeEvaluate("retained_formula(3)")
            assertEquals(9.0, nativeGetLastNumericVal(), 0.0)
            nativeEvaluate("retained_fn(3)")
            assertEquals(4.0, nativeGetLastNumericVal(), 0.0)
        }
    }

    @Test fun damagedStorageIsReportedAndNotOverwritten() {
        scenario.close()
        UserDataStorage(context).write("{broken")
        launch()
        assertTrue(activity { session(it).storageLoadFailed })
        submit("2+2")
        assertEquals(4.0, engine { nativeGetLastNumericVal() }, 0.0)
        assertEquals("{broken", UserDataStorage(context).read())
    }

    @Test fun settingsAndHiddenWelcomeSurviveRecreation() {
        assertTrue(output().isEmpty())
        selectTab(6)
        activity {
            it.findViewById<CheckBox>(R.id.btn_settings_enter_action).performClick()
        }
        scenario.recreate()
        assertFalse(activity { it.findViewById<CheckBox>(R.id.btn_settings_enter_action).isChecked })
        assertFalse(context.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE).getBoolean("enter_send_mode", true))
    }

    @Test fun plotCoordinatesAndStorageKeepDoublePrecision() {
        val snapshot = engine {
            assertEquals("ok", nativeEvaluateDetailed("plot([1,2],[1234567.89,1234568.89])")[0])
            nativeGetPlotLines() to nativeGetPlotLimits()
        }
        assertEquals(1234567.89, snapshot.first.single().y[0], 0.0)
        val storage = PlotStateStorage(context)
        storage.save(snapshot.first, snapshot.second)
        val restored = CardulatorEngine()
        try {
            restored.initializeOnce()
            await("atomic plot storage") {
                storage.restore(restored)
                restored.nativeGetPlotLines().size == 1
            }
            assertArrayEquals(snapshot.first.single().y, restored.nativeGetPlotLines().single().y, 0.0)
            assertArrayEquals(snapshot.second, restored.nativeGetPlotLimits(), 0.0)
        } finally { restored.close() }
    }

    @Test fun toolbarButtonsClearAndNavigationAndTab() {
        selectTab(0)
        activity {
            it.findViewById<EditText>(R.id.et_input).apply {
                setText("p")
                setSelection(1)
            }
            it.findViewById<View>(R.id.btn_tab).performClick()
        }
        await("tab autocompletion p -> pi") {
            activity { it.findViewById<EditText>(R.id.et_input).text.toString() == "pi" }
        }
        activity {
            it.findViewById<EditText>(R.id.et_input).append("+10")
            it.findViewById<View>(R.id.btn_nav_left).performClick()
        }
        await("cursor moved left") {
            activity { it.findViewById<EditText>(R.id.et_input).selectionStart == 4 }
        }
        activity { it.findViewById<View>(R.id.btn_nav_right).performClick() }
        await("cursor moved right") {
            activity { it.findViewById<EditText>(R.id.et_input).selectionStart == 5 }
        }
        activity {
            it.findViewById<View>(R.id.btn_clear).performClick()
        }
        await("input cleared") {
            activity { it.findViewById<EditText>(R.id.et_input).text.isEmpty() }
        }
    }

    @Test fun enterToolbarButtonInNewLineModeAndPlotNavigation() {
        selectTab(6)
        activity {
            it.findViewById<CheckBox>(R.id.btn_settings_enter_action).performClick()
        }
        await("enter send mode disabled") {
            !context.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE)
                .getBoolean("enter_send_mode", true)
        }
        selectTab(0)
        await("toolbar enter button visible") {
            activity { it.findViewById<View>(R.id.btn_enter).visibility == View.VISIBLE }
        }
        activity {
            it.findViewById<EditText>(R.id.et_input).setText("plot(sin(x))")
            it.findViewById<View>(R.id.btn_enter).performClick()
        }
        await("plot view visible and tab switched") {
            activity {
                it.findViewById<Spinner>(R.id.spinner_tabs).selectedItemPosition == 5 &&
                    it.findViewById<View>(R.id.plot_view).visibility == View.VISIBLE &&
                    it.findViewById<View>(R.id.toolbar_keyboard).visibility == View.GONE
            }
        }
        // Restore enter mode to send
        selectTab(6)
        activity {
            it.findViewById<CheckBox>(R.id.btn_settings_enter_action).performClick()
        }
    }

    @Test fun highlightingIsImmediateAndCommentsMaskTokensInBothEditors() {
        fun checkEditor(editor: EditText) {
            val source = "# 1. - sin(2)\n// 3 + [4]\n\"# 5 -\" + 6"
            editor.setText(source)
            fun colorsAt(index: Int) = editor.text
                .getSpans(index, index + 1, ForegroundColorSpan::class.java)
                .map { it.foregroundColor }.toSet()
            for (token in listOf("1", "-", "sin", "2", "3", "[")) {
                assertEquals("comment token $token", setOf(ThemePalette.fgDim), colorsAt(source.indexOf(token)))
            }
            assertEquals(setOf(ThemePalette.green), colorsAt(source.indexOf("5")))
            assertEquals(setOf(ThemePalette.purple), colorsAt(source.lastIndexOf("6")))
            // Check during the edit itself, before any delayed callback can run.
            editor.setText("# 1")
            editor.editableText.delete(0, 2)
            assertEquals(setOf(ThemePalette.purple), colorsAt(0))
            editor.editableText.append("2")
            assertEquals(setOf(ThemePalette.purple), colorsAt(1))
            editor.setText("sin(2)+pi xor e1")
            assertEquals(setOf(ThemePalette.aqua), colorsAt(0))
            assertEquals(setOf(ThemePalette.purple), colorsAt(4))
            assertEquals(setOf(ThemePalette.orange), colorsAt(6))
            assertEquals(setOf(ThemePalette.yellow), colorsAt(7))
            assertEquals(setOf(ThemePalette.red), colorsAt(10))
            assertEquals(setOf(ThemePalette.yellow), colorsAt(14))
            fun assertMatchesFull() {
                fun snapshot(text: android.text.Spannable) = text
                    .getSpans(0, text.length, ForegroundColorSpan::class.java)
                    .map { Triple(text.getSpanStart(it), text.getSpanEnd(it), it.foregroundColor) }
                    .sortedWith(compareBy({ it.first }, { it.second }, { it.third }))
                val full = android.text.SpannableStringBuilder(editor.text.toString())
                CalculatorSyntaxHighlighter().highlight(full, 0, full.toString())
                assertEquals("incremental/full colors: ${editor.text}", snapshot(full), snapshot(editor.text))
            }
            editor.setText("(\n1 + [2]\n)\n\"two\nlines\" +3\n#4")
            assertMatchesFull()
            editor.editableText.replace(0, 1, "{ ")
            assertMatchesFull()
            editor.editableText.replace(0, 2, "//")
            assertMatchesFull()
            editor.editableText.delete(0, 2)
            assertMatchesFull()
            val openingQuote = editor.text.indexOf('"')
            editor.editableText.delete(openingQuote, openingQuote + 1)
            assertMatchesFull()
            editor.editableText.insert(0, "\" ")
            assertMatchesFull()
            editor.editableText.replace(0, editor.length(), "sin(1)\npi")
            assertMatchesFull()
            editor.editableText.replace(3, 7, "2+")
            assertMatchesFull()
        }
        activity { checkEditor(it.findViewById(R.id.et_input)) }
        selectTab(1)
        activity { it.findViewById<View>(R.id.btn_add_item).performClick() }
        awaitView("script editor ready") {
            onView(withId(R.id.et_script_code)).inRoot(isDialog()).check(matches(isDisplayed()))
        }
        onView(withId(R.id.et_script_code)).inRoot(isDialog()).check { view, error ->
            if (error != null) throw error
            checkEditor(view as EditText)
        }
    }

    @Test fun replKeepsInputFocusWhenResultsScroll() {
        activity { it.findViewById<EditText>(R.id.et_input).requestFocus() }
        repeat(20) { submit("$it+1") }
        await("last result rendered") { output().contains("> 19+1") }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(activity { it.findViewById<EditText>(R.id.et_input).hasFocus() })
    }

    @Test fun toolbarHapticsPreferenceSurvivesRotation() {
        selectTab(6)
        activity { screen ->
            val checkbox = screen.findViewById<CheckBox>(R.id.cb_toolbar_haptics)
            assertFalse(checkbox.isChecked)
            checkbox.performClick()
            assertTrue(screen.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE)
                .getBoolean("toolbar_haptics", false))
        }
        scenario.recreate()
        selectTab(6)
        activity { screen ->
            val checkbox = screen.findViewById<CheckBox>(R.id.cb_toolbar_haptics)
            assertTrue(checkbox.isChecked)
            checkbox.performClick()
            assertFalse(screen.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE)
                .getBoolean("toolbar_haptics", true))
        }
    }

    @Test fun fullBackupRestoresFontCollectionFunctionsAndHistory() {
        val systemFonts = File("/system/fonts").listFiles().orEmpty()
            .filter { it.isFile && it.extension in listOf("ttf", "otf") && it.length() in 12..FontFileFormat.MAX_BYTES.toLong() }
            .sortedBy(File::length).distinctBy { FileDigests.sha256(it) }.take(2)
        assertEquals("Two platform font fixtures are required", 2, systemFonts.size)
        activity { session(it).importFonts(context, systemFonts.map(android.net.Uri::fromFile)) }
        await("two imported fonts") {
            activity { session(it).fontBusy.value == false && session(it).fontSelection.value?.entries?.size == 2 }
        }
        val selectedId = activity { session(it).fontSelection.value!!.entries.first().id }
        activity { session(it).chooseFont(context, selectedId) }
        await("selected first font") { activity { session(it).fontSelection.value?.id == selectedId } }
        submit("backup_value=1/7")
        submit("backup_array=[1,2,3]")
        submit("backup_formula(x)=x+1")
        submit("fn backup_function(x) { return x+2 }")
        val history = activity { session(it).replHistory.toList() }
        val display = activity { session(it).replDisplayItems.toList() }
        val scripts = activity { session(it).userScripts.toList() }
        val slots = "black red green yellow blue magenta cyan white bright_black bright_red bright_green " +
            "bright_yellow bright_blue bright_magenta bright_cyan bright_white"
        val palettes = listOf("First" to "#282828", "Second" to "#3c3836").map { (name, color) ->
            val rgb = org.json.JSONObject()
            slots.split(' ').forEach { rgb.put(it, color) }
            ThemeLibrary.parse(org.json.JSONObject().put("name", name).put("dark", rgb).toString(), name)
        }
        val themes = ThemeLibrary.State(palettes, selected = 2)
        val prefs = context.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString(ThemeLibrary.KEY, ThemeLibrary.encode(themes)).commit())
        val fonts = CalculatorFontSettings(context)
        val backup = CalculatorBackup(context, fonts)
        val archive = File(context.cacheDir, "full-backup-test.zip")
        try {
            engine {
                backup.export(android.net.Uri.fromFile(archive), CalculatorStateCodec.capture(this, scripts, history, display))
            }
            submit("backup_value=999")
            assertTrue(prefs.edit().remove(ThemeLibrary.KEY).commit())
            val prepared = engine { backup.restore(android.net.Uri.fromFile(archive), this) }
            try {
                assertEquals(themes, ThemeLibrary.decode(prefs.getString(ThemeLibrary.KEY, null)!!))
                assertEquals(selectedId, prepared.font.id)
                assertEquals(2, prepared.font.entries.size)
                assertEquals(history, prepared.state.commands)
                assertEquals(display.size, prepared.state.display.size)
                assertEquals(1.0 / 7, prepared.engine.nativeValues(false).first { it.name == "backup_value" }.scalar, 0.0)
                prepared.engine.nativeEvaluate("backup_function(3)")
                assertEquals(5.0, prepared.engine.nativeGetLastNumericVal(), 0.0)
                prepared.engine.nativeEvaluate("backup_formula(3)")
                assertEquals(4.0, prepared.engine.nativeGetLastNumericVal(), 0.0)
                assertArrayEquals(doubleArrayOf(1.0, 2.0, 3.0),
                    prepared.engine.nativeValues(false).first { it.name == "backup_array" }.elements, 0.0)
            } finally { prepared.engine.close() }
            val saved = UserDataStorage(context).read()
            archive.writeText("invalid archive")
            try {
                engine { backup.restore(android.net.Uri.fromFile(archive), this) }
                fail("Invalid backup accepted")
            } catch (_: IllegalArgumentException) { }
            assertEquals(saved, UserDataStorage(context).read())
            assertEquals(selectedId, fonts.library.state().active)
        } finally { archive.delete() }
    }

    private fun containsCard(screen: MainActivity, title: String, subtitle: String): Boolean {
        val container = screen.findViewById<ViewGroup>(R.id.items_container)
        fun hasText(view: View, expected: String): Boolean = view.isShown &&
            ((view is TextView && view.text.toString().trim() == expected) ||
                (view is ViewGroup && (0 until view.childCount).any { hasText(view.getChildAt(it), expected) }))
        return (0 until container.childCount).any { index ->
            val card = container.getChildAt(index)
            hasText(card, title) && hasText(card, subtitle)
        }
    }

    @Test fun variablesConstantsAndFormulasShowOwnCards() {
        submit("ui_var_sample=99.5")
        submit("const UI_CONST_SAMPLE=123.25")
        submit("ui_formula_sample(x)=x+7")
        selectTab(4)
        await("variable name and value in the same card") {
            activity { containsCard(it, "ui_var_sample", "= 99.5") }
        }
        selectTab(3)
        await("user constant name and value in the same card") {
            activity { containsCard(it, "UI_CONST_SAMPLE", "= 123.25") }
        }
        assertFalse(activity { containsLabel(it.findViewById(R.id.items_container), "ui_var_sample") })
        selectTab(2)
        await("formula signature and expression in the same card") {
            activity { containsCard(it, "ui_formula_sample(x)", "= x+7") }
        }
        assertFalse(activity { containsLabel(it.findViewById(R.id.items_container), "UI_CONST_SAMPLE") })
    }
}
