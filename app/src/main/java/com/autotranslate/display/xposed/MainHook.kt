package com.autotranslate.display.xposed

import android.app.Application
import android.content.Context
import android.text.Spanned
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
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.WeakHashMap

/**
 * LSPosed entry point hooking TextView, Hints, Toasts, Toolbars, and optional WebView JS.
 */
class MainHook : IXposedHookLoadPackage {

    private val isApplying = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    private val pendingViewTexts = WeakHashMap<TextView, String>()

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName == BuildConfig.APPLICATION_ID) {
            hookSelfStatus(lpparam.classLoader)
            return
        }

        val client = HookTranslationClient(lpparam.packageName)

        hookApplicationContext(client)
        hookTextView(client)
        hookTextViewHints(client)
        hookToasts(client)
        hookToolbars(lpparam.classLoader, client)
        hookWebViewOptional(client)
    }

    private fun hookSelfStatus(classLoader: ClassLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                LSPosedStatus::class.java.name,
                classLoader,
                "isModuleActive",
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
                        if (tv is EditText) return
                        if (client.appContext == null) {
                            client.appContext = tv.context?.applicationContext
                        }
                        if (!client.isTranslationActive()) return

                        val cs = param.args[0] as? CharSequence ?: return
                        if (hasReplacementSpan(cs)) return

                        val raw = cs.toString()
                        if (!CjkDetector.shouldTranslate(raw)) {
                            synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
                            return
                        }

                        val cached = client.getCachedOrGlossary(raw)
                        if (cached != null) {
                            synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
                            param.args[0] = cached
                            return
                        }

                        synchronized(pendingViewTexts) {
                            pendingViewTexts[tv] = raw
                        }
                        client.enqueue(raw) { translated ->
                            val expected = synchronized(pendingViewTexts) { pendingViewTexts[tv] }
                            if (expected == raw && tv.isAttachedToWindow) {
                                synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
                                applySafely {
                                    tv.text = translated
                                }
                            } else if (expected == raw) {
                                synchronized(pendingViewTexts) { pendingViewTexts.remove(tv) }
                                applySafely {
                                    tv.text = translated
                                }
                            }
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            XposedBridge.log("AutoTranslateDisplay: TextView hook error: ${t.message}")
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
                        client.enqueue(raw) { translated ->
                            applySafely { tv.hint = translated }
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
                                val toolbarObj = param.thisObject
                                client.enqueue(raw) { translated ->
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

    private fun hasReplacementSpan(cs: CharSequence): Boolean {
        if (cs !is Spanned) return false
        val spans = cs.getSpans(0, cs.length, ReplacementSpan::class.java)
        return spans != null && spans.isNotEmpty()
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
