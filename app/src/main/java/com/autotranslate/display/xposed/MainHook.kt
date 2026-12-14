package com.autotranslate.display.xposed

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.text.BoringLayout
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.ReplacementSpan
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import android.widget.Toolbar
import com.autotranslate.display.BuildConfig
import com.autotranslate.display.util.CjkDetector
import com.autotranslate.display.util.LSPosedStatus
import com.autotranslate.display.util.SpannedSegmenter
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * LSPosed entry point hooking TextView (including Spanned posts with emojis/icons, append,
 * char[], onPreDraw), Hints, Toasts, Toolbars, StaticLayout/BoringLayout/Layout.draw (BBS/custom views),
 * and optional WebView JS.
 */
class MainHook : IXposedHookLoadPackage {

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    private val isApplying = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    private val isDrawingReplacement = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    private val pendingViewTexts = WeakHashMap<TextView, String>()
    private val checkedPreDrawTexts = WeakHashMap<TextView, String>()
    private val replacementLayouts = WeakHashMap<Layout, StaticLayout>()
    private val enqueuedLayouts = WeakHashMap<Layout, String>()
    private val enqueuedSources = HashSet<String>()

    @Volatile
    private var activeActivityRef: WeakReference<Activity>? = null

    @Volatile
    private var invalidateScheduled = false

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName == BuildConfig.APPLICATION_ID) {
            hookSelfStatus(lpparam.classLoader)
            return
        }

        XposedBridge.log("AutoTranslateDisplay v${BuildConfig.VERSION_NAME}: attached to ${lpparam.packageName}")
        val client = HookTranslationClient(lpparam.packageName)

        hookApplicationContext(client)
        hookActivityResume()
        hookTextView(client)
        hookTextViewCharArray(client)
        hookTextViewAppend(client)
        hookTextViewPreDraw(client)
        hookZealerBbsWidgets(lpparam.classLoader, client)
        hookTextViewHints(client)
        hookToasts(client)
        hookToolbars(lpparam.classLoader, client)
        hookStaticAndBoringLayouts(client)
        hookLayoutDraw(client)
        hookWebViewOptional(client)
    }

    private fun hookSelfStatus(classLoader: ClassLoader) {
        try {
            val statusClass = XposedHelpers.findClass(LSPosedStatus::class.java.name, classLoader)
            XposedHelpers.setStaticBooleanField(statusClass, "selfHooked", true)
            XposedHelpers.findAndHookMethod(
                statusClass,
                "isSelfHooked",
                XC_MethodReplacement.returnConstant(true)
            )
        } catch (t: Throwable) {
            XposedBridge.log("AutoTranslateDisplay: failed self-hook: ${t.message}")
        }
    }

    private fun hookApplicationContext(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                Application::class.java,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val app = param.thisObject as? Application ?: return
                        if (client.appContext == null) {
                            client.appContext = app.applicationContext
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun hookActivityResume() {
        try {
            XposedHelpers.findAndHookMethod(
                Activity::class.java,
                "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        activeActivityRef = WeakReference(activity)
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun invalidateActiveDecorView() {
        mainHandler.post {
            if (invalidateScheduled) return@post
            invalidateScheduled = true
            mainHandler.postDelayed({
                invalidateScheduled = false
                try {
                    val decor = activeActivityRef?.get()?.window?.decorView ?: return@postDelayed
                    decor.requestLayout()
                    decor.invalidate()
                } catch (_: Throwable) {
                }
            }, 200L)
        }
    }

    private fun isEditableInput(tv: TextView): Boolean {
        return tv is EditText && (tv.keyListener != null || tv.isFocusableInTouchMode)
    }

    private fun hookTextView(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "setText",
                CharSequence::class.java,
                TextView.BufferType::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (isApplying.get() == true) return
                        val tv = param.thisObject as? TextView ?: return
                        if (isEditableInput(tv)) return
                        if (client.appContext == null) {
                            client.appContext = tv.context?.applicationContext
                        }
                        if (!client.isTranslationActive()) return

                        val cs = param.args[0] as? CharSequence ?: return
                        val bufferType = (param.args[1] as? TextView.BufferType) ?: TextView.BufferType.NORMAL
                        handleTextViewText(tv, cs, bufferType, param, client)
                    }
                }
            )
        } catch (t: Throwable) {
            XposedBridge.log("AutoTranslateDisplay: TextView hook error: ${t.message}")
        }
    }

    private fun hookTextViewCharArray(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "setText",
                CharArray::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (isApplying.get() == true) return
                        val tv = param.thisObject as? TextView ?: return
                        if (isEditableInput(tv) || !client.isTranslationActive()) return
                        val cs = tv.text ?: return
                        if (CjkDetector.shouldTranslate(cs)) {
                            handleTextViewText(tv, cs, TextView.BufferType.NORMAL, null, client)
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun hookTextViewAppend(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "append",
                CharSequence::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (isApplying.get() == true) return
                        val tv = param.thisObject as? TextView ?: return
                        if (isEditableInput(tv) || !client.isTranslationActive()) return
                        val cs = tv.text ?: return
                        if (CjkDetector.shouldTranslate(cs)) {
                            handleTextViewText(tv, cs, TextView.BufferType.SPANNABLE, null, client)
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun hookTextViewPreDraw(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "onPreDraw",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (isApplying.get() == true) return
                        val tv = param.thisObject as? TextView ?: return
                        if (isEditableInput(tv) || !client.isTranslationActive()) return
                        val cs = tv.text ?: return
                        if (cs.isEmpty()) return
                        val raw = cs.toString()

                        val alreadyChecked = synchronized(checkedPreDrawTexts) {
                            if (checkedPreDrawTexts[tv] == raw) {
                                true
                            } else {
                                checkedPreDrawTexts[tv] = raw
                                false
                            }
                        }
                        if (alreadyChecked) return

                        if (CjkDetector.shouldTranslate(raw)) {
                            handleTextViewText(tv, cs, TextView.BufferType.SPANNABLE, null, client)
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun hookZealerBbsWidgets(classLoader: ClassLoader, client: HookTranslationClient) {
        val originalTextClasses = listOf(
            "com.zealer.common.widget.powertext.LabelTextView",
            "com.zealer.common.widget.powertext.ExpandableTextView"
        )
        for (clsName in originalTextClasses) {
            try {
                val cls = XposedHelpers.findClassIfExists(clsName, classLoader) ?: continue
                XposedBridge.hookAllMethods(
                    cls,
                    "setOriginalText",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (isApplying.get() == true) return
                            if (!client.isTranslationActive()) return
                            if (param.args.isNullOrEmpty()) return
                            val tv = param.thisObject as? TextView ?: return
                            val cs = param.args[0] as? CharSequence ?: return
                            val raw = cs.toString()
                            if (!CjkDetector.shouldTranslate(raw)) return

                            val resolved = tryResolveSync(cs, client)
                            if (resolved != null) {
                                synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
                                param.args[0] = resolved
                                return
                            }

                            enqueueForCustomSetter(tv, cs, client) { targetTv, translatedCs ->
                                XposedHelpers.callMethod(targetTv, "setOriginalText", translatedCs)
                            }
                        }
                    }
                )
            } catch (_: Throwable) {
            }
        }

        try {
            val expandCls = XposedHelpers.findClassIfExists(
                "com.zealer.common.widget.expand.ExpandableTextView",
                classLoader
            )
            if (expandCls != null) {
                XposedBridge.hookAllMethods(
                    expandCls,
                    "updateForRecyclerView",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (isApplying.get() == true) return
                            if (!client.isTranslationActive()) return
                            if (param.args.isNullOrEmpty()) return
                            val tv = param.thisObject as? TextView ?: return
                            val cs = param.args[0] as? CharSequence ?: return
                            val raw = cs.toString()
                            if (!CjkDetector.shouldTranslate(raw)) return

                            val resolved = tryResolveSync(cs, client)
                            if (resolved != null) {
                                synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
                                param.args[0] = resolved
                                return
                            }

                            enqueueForCustomSetter(tv, cs, client) { targetTv, translatedCs ->
                                targetTv.text = translatedCs
                            }
                        }
                    }
                )
            }
        } catch (_: Throwable) {
        }
    }

    private fun enqueueForCustomSetter(
        tv: TextView,
        cs: CharSequence,
        client: HookTranslationClient,
        applyTranslated: (TextView, CharSequence) -> Unit
    ) {
        val raw = cs.toString()
        val ranges = extractReplacementRanges(cs)
        val tvRef = WeakReference(tv)
        synchronized(pendingViewTexts) { pendingViewTexts[tv] = raw }

        if (ranges.isEmpty()) {
            client.enqueue(raw) { translated ->
                val targetTv = tvRef.get() ?: return@enqueue
                val expected = synchronized(pendingViewTexts) { pendingViewTexts[targetTv] }
                if (expected == raw) {
                    synchronized(pendingViewTexts) { pendingViewTexts.remove(targetTv) }
                    synchronized(checkedPreDrawTexts) { checkedPreDrawTexts[targetTv] = translated }
                    applySafely { applyTranslated(targetTv, translated) }
                }
            }
        } else {
            val segments = SpannedSegmenter.split(raw, ranges)
            val cjkPieces = segments.filterIsInstance<SpannedSegmenter.Segment.Text>()
                .map { it.content }
                .filter { CjkDetector.shouldTranslate(it) }
            if (cjkPieces.isEmpty()) return

            client.enqueueAll(cjkPieces) { translatedMap ->
                val targetTv = tvRef.get() ?: return@enqueueAll
                val expected = synchronized(pendingViewTexts) { pendingViewTexts[targetTv] }
                if (expected == raw) {
                    synchronized(pendingViewTexts) { pendingViewTexts.remove(targetTv) }
                    val rebuilt = rebuildSpanned(cs, segments, translatedMap)
                    synchronized(checkedPreDrawTexts) {
                        checkedPreDrawTexts[targetTv] = rebuilt.toString()
                    }
                    applySafely { applyTranslated(targetTv, rebuilt) }
                }
            }
        }
    }

    private fun handleTextViewText(
        tv: TextView,
        cs: CharSequence,
        bufferType: TextView.BufferType,
        param: XC_MethodHook.MethodHookParam?,
        client: HookTranslationClient
    ) {
        val raw = cs.toString()
        if (!CjkDetector.shouldTranslate(raw)) {
            synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
            return
        }

        val ranges = extractReplacementRanges(cs)
        if (ranges.isEmpty()) {
            val cached = client.getCachedOrGlossary(raw)
            if (cached != null) {
                synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
                synchronized(checkedPreDrawTexts) { checkedPreDrawTexts[tv] = cached }
                if (param != null) {
                    param.args[0] = cached
                } else {
                    applySafely { tv.setText(cached, bufferType) }
                }
                return
            }

            val tvRef = WeakReference(tv)
            synchronized(pendingViewTexts) { pendingViewTexts[tv] = raw }
            client.enqueue(raw) { translated ->
                val targetTv = tvRef.get() ?: return@enqueue
                val expected = synchronized(pendingViewTexts) { pendingViewTexts[targetTv] }
                if (expected == raw) {
                    synchronized(pendingViewTexts) { pendingViewTexts.remove(targetTv) }
                    synchronized(checkedPreDrawTexts) { checkedPreDrawTexts[targetTv] = translated }
                    applySafely { targetTv.setText(translated, bufferType) }
                }
            }
            return
        }

        val segments = SpannedSegmenter.split(raw, ranges)
        val cjkPieces = segments.filterIsInstance<SpannedSegmenter.Segment.Text>()
            .map { it.content }
            .filter { CjkDetector.shouldTranslate(it) }

        if (cjkPieces.isEmpty()) {
            synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
            return
        }

        val cachedMap = LinkedHashMap<String, String>()
        var allCached = true
        for (piece in cjkPieces) {
            val norm = CjkDetector.normalizeKey(piece)
            val hit = client.getCachedOrGlossary(piece)
            if (hit != null) {
                cachedMap[norm] = hit
            } else {
                allCached = false
            }
        }

        if (allCached) {
            val rebuilt = rebuildSpanned(cs, segments, cachedMap)
            synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
            synchronized(checkedPreDrawTexts) { checkedPreDrawTexts[tv] = rebuilt.toString() }
            if (param != null) {
                param.args[0] = rebuilt
            } else {
                applySafely { tv.setText(rebuilt, bufferType) }
            }
            return
        }

        val tvRef = WeakReference(tv)
        synchronized(pendingViewTexts) { pendingViewTexts[tv] = raw }
        client.enqueueAll(cjkPieces) { translatedMap ->
            val targetTv = tvRef.get() ?: return@enqueueAll
            val expected = synchronized(pendingViewTexts) { pendingViewTexts[targetTv] }
            if (expected == raw) {
                synchronized(pendingViewTexts) { pendingViewTexts.remove(targetTv) }
                val rebuilt = rebuildSpanned(cs, segments, translatedMap)
                synchronized(checkedPreDrawTexts) { checkedPreDrawTexts[targetTv] = rebuilt.toString() }
                applySafely { targetTv.setText(rebuilt, bufferType) }
            }
        }
    }

    private fun extractReplacementRanges(cs: CharSequence): List<SpannedSegmenter.SpanRange> {
        if (cs !is Spanned) return emptyList()
        val spans = cs.getSpans(0, cs.length, ReplacementSpan::class.java)
        if (spans.isNullOrEmpty()) return emptyList()
        val ranges = ArrayList<SpannedSegmenter.SpanRange>(spans.size)
        for (span in spans) {
            val s = cs.getSpanStart(span)
            val e = cs.getSpanEnd(span)
            if (s in 0 until e) {
                ranges.add(SpannedSegmenter.SpanRange(s, e))
            }
        }
        return ranges
    }

    private fun rebuildSpanned(
        original: CharSequence,
        segments: List<SpannedSegmenter.Segment>,
        translatedMap: Map<String, String>
    ): CharSequence {
        val sb = SpannableStringBuilder()
        val spanned = original as? Spanned
        val styles = spanned?.getSpans(0, original.length, CharacterStyle::class.java)
            ?.filter { it !is ReplacementSpan }
            ?: emptyList()

        for (seg in segments) {
            when (seg) {
                is SpannedSegmenter.Segment.Protected -> {
                    sb.append(original, seg.start, seg.end)
                }

                is SpannedSegmenter.Segment.Text -> {
                    val norm = CjkDetector.normalizeKey(seg.content)
                    val out = translatedMap[norm] ?: seg.content
                    val outStart = sb.length
                    sb.append(out)
                    val outEnd = sb.length
                    if (spanned != null && outEnd > outStart) {
                        for (style in styles) {
                            val s = spanned.getSpanStart(style)
                            val e = spanned.getSpanEnd(style)
                            if (s <= seg.start && e >= seg.end) {
                                try {
                                    sb.setSpan(style, outStart, outEnd, spanned.getSpanFlags(style))
                                } catch (_: Throwable) {
                                }
                            }
                        }
                    }
                }
            }
        }
        return sb
    }

    private fun tryResolveSync(cs: CharSequence, client: HookTranslationClient): CharSequence? {
        val raw = cs.toString()
        if (!CjkDetector.shouldTranslate(raw)) return null
        val ranges = extractReplacementRanges(cs)
        if (ranges.isEmpty()) {
            return client.getCachedOrGlossary(raw)
        }
        val segments = SpannedSegmenter.split(raw, ranges)
        val cjkPieces = segments.filterIsInstance<SpannedSegmenter.Segment.Text>()
            .map { it.content }
            .filter { CjkDetector.shouldTranslate(it) }
        if (cjkPieces.isEmpty()) return null
        val map = LinkedHashMap<String, String>()
        for (piece in cjkPieces) {
            val hit = client.getCachedOrGlossary(piece) ?: return null
            map[CjkDetector.normalizeKey(piece)] = hit
        }
        return rebuildSpanned(cs, segments, map)
    }

    private fun enqueueCharSequenceAndInvalidate(cs: CharSequence, client: HookTranslationClient) {
        val raw = cs.toString()
        val shouldEnqueue = synchronized(enqueuedSources) {
            if (enqueuedSources.contains(raw)) {
                false
            } else {
                enqueuedSources.add(raw)
                true
            }
        }
        if (!shouldEnqueue) return

        val ranges = extractReplacementRanges(cs)
        if (ranges.isEmpty()) {
            client.enqueue(raw) {
                synchronized(enqueuedSources) { enqueuedSources.remove(raw) }
                invalidateActiveDecorView()
            }
        } else {
            val cjkPieces = SpannedSegmenter.split(raw, ranges)
                .filterIsInstance<SpannedSegmenter.Segment.Text>()
                .map { it.content }
                .filter { CjkDetector.shouldTranslate(it) }
            if (cjkPieces.isEmpty()) return
            client.enqueueAll(cjkPieces) {
                synchronized(enqueuedSources) { enqueuedSources.remove(raw) }
                invalidateActiveDecorView()
            }
        }
    }

    private fun hookStaticAndBoringLayouts(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                StaticLayout.Builder::class.java,
                "obtain",
                CharSequence::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                TextPaint::class.java,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (isApplying.get() == true || isDrawingReplacement.get() == true) return
                        if (!client.isTranslationActive() || !client.shouldTranslateCustomLayouts()) return
                        val source = param.args[0] as? CharSequence ?: return
                        val start = param.args[1] as? Int ?: return
                        val end = param.args[2] as? Int ?: return
                        if (start != 0 || end != source.length) return
                        if (!CjkDetector.shouldTranslate(source)) return

                        val resolved = tryResolveSync(source, client)
                        if (resolved != null) {
                            param.args[0] = resolved
                            param.args[1] = 0
                            param.args[2] = resolved.length
                        } else {
                            enqueueCharSequenceAndInvalidate(source, client)
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }

        try {
            XposedBridge.hookAllMethods(
                BoringLayout::class.java,
                "make",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (isApplying.get() == true || isDrawingReplacement.get() == true) return
                        if (!client.isTranslationActive() || !client.shouldTranslateCustomLayouts()) return
                        if (param.args.isNullOrEmpty()) return
                        val source = param.args[0] as? CharSequence ?: return
                        if (!CjkDetector.shouldTranslate(source)) return

                        val resolved = tryResolveSync(source, client)
                        if (resolved != null) {
                            param.args[0] = resolved
                        } else {
                            enqueueCharSequenceAndInvalidate(source, client)
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun hookLayoutDraw(client: HookTranslationClient) {
        try {
            XposedBridge.hookAllMethods(
                Layout::class.java,
                "draw",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (isDrawingReplacement.get() == true) return
                        val obj = param.thisObject
                        if (obj !is StaticLayout && obj !is BoringLayout) return
                        if (!client.isTranslationActive() || !client.shouldTranslateCustomLayouts()) return
                        if (param.args.isNullOrEmpty()) return
                        val canvas = param.args[0] as? Canvas ?: return

                        val layout = obj as Layout
                        val cs = layout.text ?: return
                        val raw = cs.toString()
                        if (!CjkDetector.shouldTranslate(raw)) return

                        val cachedReplacement = synchronized(replacementLayouts) {
                            replacementLayouts[layout]
                        }
                        if (cachedReplacement != null) {
                            drawReplacementLayout(cachedReplacement, canvas, param)
                            return
                        }

                        val resolved = tryResolveSync(cs, client)
                        if (resolved != null) {
                            val built = buildReplacementStaticLayout(layout, resolved)
                            if (built != null) {
                                synchronized(replacementLayouts) {
                                    replacementLayouts[layout] = built
                                }
                                drawReplacementLayout(built, canvas, param)
                            }
                            return
                        }

                        val shouldEnqueue = synchronized(enqueuedLayouts) {
                            if (enqueuedLayouts[layout] == raw) {
                                false
                            } else {
                                enqueuedLayouts[layout] = raw
                                true
                            }
                        }
                        if (shouldEnqueue) {
                            enqueueCharSequenceAndInvalidate(cs, client)
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun buildReplacementStaticLayout(original: Layout, translated: CharSequence): StaticLayout? {
        return try {
            StaticLayout.Builder.obtain(
                translated,
                0,
                translated.length,
                original.paint,
                original.width.coerceAtLeast(1)
            )
                .setAlignment(original.alignment)
                .setLineSpacing(original.spacingAdd, original.spacingMultiplier)
                .build()
        } catch (_: Throwable) {
            null
        }
    }

    private fun drawReplacementLayout(
        replacement: StaticLayout,
        canvas: Canvas,
        param: XC_MethodHook.MethodHookParam
    ) {
        isDrawingReplacement.set(true)
        try {
            replacement.draw(canvas)
            param.result = null
        } catch (_: Throwable) {
        } finally {
            isDrawingReplacement.set(false)
        }
    }

    private fun hookTextViewHints(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "setHint",
                CharSequence::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (isApplying.get() == true) return
                        if (!client.isTranslationActive() || !client.shouldTranslateHints()) return
                        val tv = param.thisObject as? TextView ?: return
                        val cs = param.args[0] as? CharSequence ?: return
                        val raw = cs.toString()
                        if (!CjkDetector.shouldTranslate(raw)) return

                        val cached = client.getCachedOrGlossary(raw)
                        if (cached != null) {
                            param.args[0] = cached
                            return
                        }
                        val tvRef = WeakReference(tv)
                        client.enqueue(raw) { translated ->
                            val targetTv = tvRef.get() ?: return@enqueue
                            applySafely { targetTv.hint = translated }
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun hookToasts(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                Toast::class.java,
                "makeText",
                Context::class.java,
                CharSequence::class.java,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!client.isTranslationActive() || !client.shouldTranslateToasts()) return
                        val cs = param.args[1] as? CharSequence ?: return
                        val raw = cs.toString()
                        if (!CjkDetector.shouldTranslate(raw)) return
                        client.getCachedOrGlossary(raw)?.let {
                            param.args[1] = it
                        } ?: client.enqueue(raw) { /* warmed cache for next toast */ }
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun hookToolbars(classLoader: ClassLoader, client: HookTranslationClient) {
        val toolbarClasses = listOf(
            Toolbar::class.java.name,
            "androidx.appcompat.widget.Toolbar"
        )
        for (clsName in toolbarClasses) {
            try {
                val cls = XposedHelpers.findClassIfExists(clsName, classLoader) ?: continue
                for (methodName in listOf("setTitle", "setSubtitle")) {
                    XposedHelpers.findAndHookMethod(
                        cls,
                        methodName,
                        CharSequence::class.java,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (isApplying.get() == true) return
                                if (!client.isTranslationActive()) return
                                val cs = param.args[0] as? CharSequence ?: return
                                val raw = cs.toString()
                                if (!CjkDetector.shouldTranslate(raw)) return

                                val cached = client.getCachedOrGlossary(raw)
                                if (cached != null) {
                                    param.args[0] = cached
                                    return
                                }
                                val toolbarRef = WeakReference(param.thisObject)
                                client.enqueue(raw) { translated ->
                                    val toolbarObj = toolbarRef.get() ?: return@enqueue
                                    applySafely {
                                        XposedHelpers.callMethod(toolbarObj, methodName, translated)
                                    }
                                }
                            }
                        }
                    )
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun hookWebViewOptional(client: HookTranslationClient) {
        try {
            XposedHelpers.findAndHookMethod(
                WebViewClient::class.java,
                "onPageFinished",
                WebView::class.java,
                String::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!client.isTranslationActive() || !client.shouldTranslateWebView()) return
                        val webView = param.args[0] as? WebView ?: return
                        injectWebViewTranslator(webView, client)
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun injectWebViewTranslator(webView: WebView, client: HookTranslationClient) {
        runCatching {
            val collectJs = """
                (function() {
                  var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
                  var out = [];
                  var n;
                  while (n = w.nextNode()) {
                    var t = n.nodeValue ? n.nodeValue.trim() : '';
                    if (t && /[\u4e00-\u9fff]/.test(t) && out.indexOf(t) === -1) {
                      out.push(t);
                      if (out.length >= 40) break;
                    }
                  }
                  return JSON.stringify(out);
                })();
            """.trimIndent()
            webView.evaluateJavascript(collectJs) { jsonStr ->
                runCatching {
                    val unquoted = org.json.JSONTokener(jsonStr).nextValue() as? String ?: return@runCatching
                    val arr = org.json.JSONArray(unquoted)
                    for (i in 0 until arr.length()) {
                        val txt = arr.optString(i, "")
                        if (CjkDetector.shouldTranslate(txt)) {
                            client.enqueue(txt) { translated ->
                                val escapedSrc = org.json.JSONObject.quote(txt)
                                val escapedDst = org.json.JSONObject.quote(translated)
                                val replaceJs = """
                                    (function(){
                                      var s=$escapedSrc, d=$escapedDst;
                                      var w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,null,false), n;
                                      while(n=w.nextNode()){ if(n.nodeValue && n.nodeValue.trim()===s){ n.nodeValue=d; } }
                                    })();
                                """.trimIndent()
                                webView.post { webView.evaluateJavascript(replaceJs, null) }
                            }
                        }
                    }
                }
            }
        }
    }

    private inline fun applySafely(block: () -> Unit) {
        isApplying.set(true)
        try {
            block()
        } catch (_: Throwable) {
        } finally {
            isApplying.set(false)
        }
    }
}
