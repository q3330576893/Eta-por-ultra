package io.github.mangi.eta.agent.browser

import org.json.JSONObject
import java.util.Locale

/**
 * 注入页面的语义快照纯 JS 脚本。
 *
 * 语义对齐上游 `BrowserSnapshotScript.captureSnapshot`：
 * - TreeWalker 遍历普通 DOM、开放 shadowRoot、同源 iframe；
 * - 对可交互候选（a[href]/button/input/select/textarea/.../[role]/[tabindex]/[onclick]/
 *   cursor:pointer）做 isRendered 判定（hidden/inert/aria-hidden/display/visibility/opacity）；
 * - 给候选元素打 `data-eta-ref` 属性（e1、e2 ...），并在
 *   `globalThis.__etaBrowserSnapshot` 里登记 snapshotId -> ref -> Element 的映射；
 * - 返回 JSON.stringify({ok:true, value:{snapshot_id, viewport_width, viewport_height,
 *   scroll_x, scroll_y, scroll_height, total, offset, next_offset, truncated, elements, iframes}})；
 * - elements 的 item 字段与上游一致：ref/role/name/text/sensitive/in_viewport/disabled/
 *   x/y/width/height，以及可选的 value/checked/selected/expanded；本移植额外带
 *   visible/clickable/scroll_container/frame_id/frame_origin。
 *
 * 所有脚本都是纯 JS 文本，可交给 WebView.evaluateJavascript；没有 Kotlin/Android 引用。
 * captureSnapshot 返回完整 IIFE（直接 evaluateJavascript）；captureSnapshotBody 返回
 * 语句体，可喂给 [BrowserDomScripts.wrap]（和本地 evaluateObject 的 body 形态一致）。
 */
object BrowserSemanticScripts {
    const val REF_ATTRIBUTE: String = "data-eta-ref"
    const val STATE_GLOBAL: String = "__etaBrowserSnapshot"
    const val DEFAULT_LIMIT: Int = 120
    private const val MAX_LIMIT: Int = 300

    /**
     * 构建可直接 `WebView.evaluateJavascript` 的完整快照脚本。
     *
     * 返回的是 JSON 字符串（JSON.stringify 的字符串结果）；WebView evaluateJavascript
     * 还会把它作为字符串再 JSON 编码一次，交给 [BrowserSemanticSnapshot.parse] 即可。
     */
    fun captureSnapshot(
        snapshotId: String,
        scope: String = "viewport",
        filterRole: String? = null,
        filterText: String? = null,
        offset: Int = 0,
        limit: Int = DEFAULT_LIMIT,
    ): String {
        val body = captureSnapshotBody(snapshotId, scope, filterRole, filterText, offset, limit)
        return "(function(){\n" + body + "\n})();"
    }

    /**
     * 与 [captureSnapshot] 相同的语句体，但不带外层 IIFE。
     * 给本地 `BrowserDomScripts.wrap(body)` 用：wrap 会自己套 `(function(){ ... })()`。
     */
    fun captureSnapshotBody(
        snapshotId: String,
        scope: String = "viewport",
        filterRole: String? = null,
        filterText: String? = null,
        offset: Int = 0,
        limit: Int = DEFAULT_LIMIT,
    ): String {
        val normalizedScope = if (scope.trim().equals("document", ignoreCase = true)) "document" else "viewport"
        val roleLiteral = filterRole?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }?.let(JSONObject::quote) ?: "null"
        val textLiteral = filterText?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)?.let(JSONObject::quote) ?: "null"
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        return buildString {
            append("var SNAPSHOT_ID = ").append(JSONObject.quote(snapshotId)).append(";\n")
            append("var SCOPE = ").append(JSONObject.quote(normalizedScope)).append(";\n")
            append("var FILTER_ROLE = ").append(roleLiteral).append(";\n")
            append("var FILTER_TEXT = ").append(textLiteral).append(";\n")
            append("var OFFSET = ").append(safeOffset).append(";\n")
            append("var LIMIT = ").append(safeLimit).append(";\n")
            append("var REF_ATTR = ").append(JSONObject.quote(REF_ATTRIBUTE)).append(";\n")
            append("var STATE_KEY = ").append(JSONObject.quote(STATE_GLOBAL)).append(";\n")
            append(CAPTURE_CORE)
        }
    }

    /** 清掉所有 data-eta-ref 属性和当前 snapshot 内存登记，返回 true。 */
    val CLEAR_REFS_SCRIPT: String = """
        (function(){
          try {
            var nodes = document.querySelectorAll('[data-eta-ref]');
            for (var i = 0; i < nodes.length; i++) nodes[i].removeAttribute('data-eta-ref');
          } catch (e) {}
          try { delete globalThis['__etaBrowserSnapshot']; } catch (e) {}
          return true;
        })();
    """.trimIndent()

    fun clearRefs(): String = CLEAR_REFS_SCRIPT

    /**
     * 按 ref 查回页面内存里登记的 Element 并返回它的当前几何信息。
     * 供点击/滚动前的位置校验和重新取坐标用。
     */
    fun resolveRef(ref: String): String {
        val literal = JSONObject.quote(ref)
        return """
            (function(){
              var state = null;
              try { state = globalThis['__etaBrowserSnapshot']; } catch (e) {}
              if (!state || !state.elements) return JSON.stringify({ok:false, value:null, error:'NO_SNAPSHOT'});
              var entry = state.elements[$literal];
              if (!entry || !entry.el) return JSON.stringify({ok:false, value:null, error:'REF_NOT_FOUND'});
              var el = entry.el;
              var rect = el.getBoundingClientRect();
              var ox = entry.ox || 0;
              var oy = entry.oy || 0;
              var x = Math.round(rect.left + ox);
              var y = Math.round(rect.top + oy);
              var width = Math.round(rect.width);
              var height = Math.round(rect.height);
              return JSON.stringify({ok:true, value:{
                ref: $literal,
                x: x, y: y, width: width, height: height,
                center_x: Math.round(x + width / 2), center_y: Math.round(y + height / 2),
                in_viewport: (y + height) > 0 && (x + width) > 0 && y < (window.innerHeight || 0) && x < (window.innerWidth || 0),
                connected: !!(el && el.isConnected)
              }});
            })();
        """.trimIndent()
    }

    /**
     * 脚本核心：变量前缀由 captureSnapshotBody 注入，这里只放函数与流程。
     *
     * 注意：Kotlin raw string 不做反斜杠转义（\s 原样留在 JS 正则里）。
     */
    private val CAPTURE_CORE: String = """
        var SENSITIVE_FIELDS = ['current-password', 'new-password', 'one-time-code', 'cc-number', 'cc-csc'];
        var CANDIDATE_SELECTOR = 'a[href],button,input:not([type="hidden"]),select,textarea,summary,[role],[contenteditable="true"],[contenteditable=""],[tabindex],[onclick]';
        var MAX_SCANNED = 12000;
        var DEADLINE_MS = 600;
        var scanned = 0;
        var scanTruncated = false;
        var deadline = Date.now() + DEADLINE_MS;
        var items = [];
        var iframes = [];
        var frameCounter = 0;
        var vw = Math.round(window.innerWidth || (document.documentElement ? document.documentElement.clientWidth : 0) || 0);
        var vh = Math.round(window.innerHeight || (document.documentElement ? document.documentElement.clientHeight : 0) || 0);

        function clean(value, max) {
          var text = String(value == null ? '' : value).replace(/\s+/g, ' ').trim();
          if (max && text.length > max) text = text.slice(0, max);
          return text;
        }

        function styleOf(node) {
          try {
            var d = node.ownerDocument || document;
            var w = d.defaultView || window;
            return w.getComputedStyle(node);
          } catch (e) { return null; }
        }

        function isSensitive(el) {
          var autocomplete = String(el.getAttribute('autocomplete') || '').toLowerCase();
          for (var i = 0; i < SENSITIVE_FIELDS.length; i++) {
            if (autocomplete.indexOf(SENSITIVE_FIELDS[i]) >= 0) return true;
          }
          return String(el.getAttribute('type') || '').toLowerCase() === 'password';
        }

        function parentOf(node) {
          if (node.parentElement) return node.parentElement;
          if (node.getRootNode) {
            var root = node.getRootNode();
            if (root && root.host) return root.host;
          }
          return null;
        }

        function isRendered(el) {
          var node = el;
          var depth = 0;
          while (node && node.nodeType === 1 && depth < 32) {
            depth++;
            if (node.hidden === true || node.inert === true) return false;
            if (node.getAttribute && node.getAttribute('aria-hidden') === 'true') return false;
            var style = styleOf(node);
            if (style) {
              if (style.display === 'none' || style.visibility === 'hidden' || style.visibility === 'collapse') return false;
              if (parseFloat(style.opacity) <= 0) return false;
            }
            node = parentOf(node);
          }
          var rect = el.getBoundingClientRect();
          return !!rect && rect.width > 0 && rect.height > 0;
        }

        function roleOf(el) {
          var explicit = String(el.getAttribute('role') || '').trim().toLowerCase();
          if (explicit) return explicit.split(/\s+/)[0];
          var tag = String(el.tagName || '').toLowerCase();
          var type = String(el.getAttribute('type') || '').toLowerCase();
          if (tag === 'a') return el.hasAttribute('href') ? 'link' : 'generic';
          if (tag === 'button') return 'button';
          if (tag === 'select') return 'combobox';
          if (tag === 'textarea') return 'textbox';
          if (tag === 'summary') return 'button';
          if (tag.length === 2 && tag.charAt(0) === 'h' && '123456'.indexOf(tag.charAt(1)) >= 0) return 'heading';
          if (tag === 'input') {
            if (type === 'checkbox') return 'checkbox';
            if (type === 'radio') return 'radio';
            if (type === 'button' || type === 'submit' || type === 'reset') return 'button';
            if (type === 'search') return 'searchbox';
            if (type === 'range') return 'slider';
            if (type === 'number') return 'spinbutton';
            return 'textbox';
          }
          if (el.isContentEditable) return 'textbox';
          return 'generic';
        }

        function labelTextOf(el, doc) {
          try { if (el.labels && el.labels.length > 0) return clean(el.labels[0].textContent, 80); } catch (e) {}
          if (el.id && doc) {
            try {
              var css = window.CSS && window.CSS.escape ? window.CSS.escape(el.id) : el.id;
              var label = doc.querySelector('label[for="' + String(css).replace(/"/g, '\\"') + '"]');
              if (label) return clean(label.textContent, 80);
            } catch (e) {}
          }
          try {
            var closest = el.closest ? el.closest('label') : null;
            if (closest) return clean(closest.textContent, 80);
          } catch (e) {}
          return '';
        }

        function nameOf(el, doc) {
          var labelledBy = el.getAttribute('aria-labelledby');
          if (labelledBy) {
            var ids = labelledBy.split(/\s+/);
            var parts = [];
            for (var i = 0; i < ids.length; i++) {
              var target = null;
              try { target = doc.getElementById(ids[i]); } catch (e) {}
              if (target) parts.push(clean(target.textContent, 80));
            }
            if (parts.length > 0) return clean(parts.join(' '), 140);
          }
          var aria = el.getAttribute('aria-label');
          if (aria) return clean(aria, 140);
          var alt = el.getAttribute('alt');
          if (alt) return clean(alt, 140);
          var title = el.getAttribute('title');
          if (title) return clean(title, 140);
          if (isSensitive(el)) return '';
          var placeholder = el.getAttribute('placeholder');
          if (placeholder) return clean(placeholder, 140);
          var labelText = labelTextOf(el, doc);
          if (labelText) return labelText;
          var tag = String(el.tagName || '').toUpperCase();
          if (tag === 'INPUT' && (el.type === 'button' || el.type === 'submit' || el.type === 'reset') && el.value) return clean(el.value, 140);
          return clean(el.textContent || '', 140);
        }

        function scrollInfo(el) {
          var node = parentOf(el);
          var depth = 0;
          while (node && node.nodeType === 1 && depth < 25) {
            depth++;
            var style = styleOf(node);
            if (style) {
              var oy = String(style.overflowY || '');
              var ox = String(style.overflowX || '');
              var canScroll = /(auto|scroll|overlay|hidden)/;
              if ((node.scrollHeight - node.clientHeight > 1 || node.scrollWidth - node.clientWidth > 1) && (canScroll.test(oy) || canScroll.test(ox))) {
                var rect = node.getBoundingClientRect();
                return {
                  tag: String(node.tagName || '').toLowerCase(),
                  x: Math.round(rect.left),
                  y: Math.round(rect.top),
                  width: Math.round(rect.width),
                  height: Math.round(rect.height),
                  scroll_x: Math.round(node.scrollLeft || 0),
                  scroll_y: Math.round(node.scrollTop || 0),
                  scroll_width: Math.round(node.scrollWidth || 0),
                  scroll_height: Math.round(node.scrollHeight || 0)
                };
              }
            }
            node = parentOf(node);
          }
          return null;
        }

        function maybeAccept(el, doc, ox, oy, frameId, frameOrigin) {
          if (!isRendered(el)) return;
          var rect = el.getBoundingClientRect();
          var ax = rect.left + ox;
          var ay = rect.top + oy;
          var inVp = (ay + rect.height) > 0 && (ax + rect.width) > 0 && ay < vh && ax < vw;
          if (SCOPE === 'viewport' && !inVp) return;
          var role = roleOf(el);
          if (FILTER_ROLE && role !== FILTER_ROLE) return;
          var sensitive = isSensitive(el);
          var name = nameOf(el, doc);
          var text = sensitive ? '' : clean(el.textContent || '', 120);
          if (FILTER_TEXT && name.toLowerCase().indexOf(FILTER_TEXT) < 0 && text.toLowerCase().indexOf(FILTER_TEXT) < 0) return;
          var item = {
            ref: '',
            role: role,
            name: name,
            text: text !== name ? text : '',
            sensitive: sensitive,
            visible: true,
            clickable: true,
            in_viewport: inVp,
            disabled: Boolean(el.disabled) || el.getAttribute('aria-disabled') === 'true',
            x: Math.round(ax),
            y: Math.round(ay),
            width: Math.round(rect.width),
            height: Math.round(rect.height)
          };
          if (!sensitive && typeof el.value === 'string' && el.value.length > 0 && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.tagName === 'SELECT')) {
            item.value = clean(el.value, 120);
          }
          if ('checked' in el && el.tagName === 'INPUT' && (el.type === 'checkbox' || el.type === 'radio')) {
            item.checked = Boolean(el.checked);
          }
          if (el.getAttribute('aria-selected') !== null) item.selected = el.getAttribute('aria-selected') === 'true';
          if (el.getAttribute('aria-expanded') !== null) item.expanded = el.getAttribute('aria-expanded') === 'true';
          var scroll = scrollInfo(el);
          if (scroll) item.scroll_container = scroll;
          if (frameId) {
            item.frame_id = frameId;
            if (frameOrigin) item.frame_origin = frameOrigin;
          }
          items.push({ el: el, item: item, ox: ox, oy: oy, doc: doc });
        }

        function originOf(value) {
          try { return new URL(String(value), location.href).origin; } catch (e) { return ''; }
        }

        function visitFrame(frame, ox, oy, depth) {
          var rect;
          try { rect = frame.getBoundingClientRect(); } catch (e) { return; }
          frameCounter += 1;
          var frameId = 'f' + frameCounter;
          var src = '';
          try { src = frame.src || frame.getAttribute('src') || ''; } catch (e) {}
          var childDoc = null;
          try { childDoc = frame.contentDocument || null; } catch (e) { childDoc = null; }
          var origin = '';
          var cross = true;
          if (childDoc && childDoc.documentElement) {
            cross = false;
            try { origin = String(childDoc.location.origin || ''); } catch (e) {}
          }
          if (!origin) origin = originOf(src);
          iframes.push({
            id: frameId,
            src: clean(src, 240),
            origin: clean(origin, 240),
            x: Math.round(ox + rect.left),
            y: Math.round(oy + rect.top),
            width: Math.round(rect.width),
            height: Math.round(rect.height),
            cross_origin: cross
          });
          if (childDoc && childDoc.documentElement && depth < 5) {
            walk(childDoc.body || childDoc.documentElement, ox + rect.left, oy + rect.top, frameId, clean(origin, 240), depth + 1);
          }
        }

        function walk(root, ox, oy, frameId, frameOrigin, depth) {
          if (!root || depth > 5) return;
          var ownerDoc = root.ownerDocument || document;
          var walker = ownerDoc.createTreeWalker(root, 4, null);
          var node = walker.nextNode();
          while (node) {
            scanned += 1;
            if (scanned > MAX_SCANNED || Date.now() > deadline) { scanTruncated = true; return; }
            try { if (node.hasAttribute && node.hasAttribute(REF_ATTR)) node.removeAttribute(REF_ATTR); } catch (e) {}
            var tag = String(node.tagName || '').toLowerCase();
            if (tag === 'iframe' || tag === 'frame') {
              visitFrame(node, ox, oy, depth);
            } else if (tag !== 'script' && tag !== 'style' && tag !== 'noscript' && tag !== 'template') {
              maybeAccept(node, ownerDoc, ox, oy, frameId, frameOrigin);
            }
            if (node.shadowRoot) walk(node.shadowRoot, ox, oy, frameId, frameOrigin, depth + 1);
            node = walker.nextNode();
          }
        }

        try {
          var stale = document.querySelectorAll('[' + REF_ATTR + ']');
          for (var si = 0; si < stale.length; si++) stale[si].removeAttribute(REF_ATTR);
        } catch (e) {}
        try { delete globalThis[STATE_KEY]; } catch (e) {}

        walk(document.body || document.documentElement, 0, 0, null, '', 0);

        items.sort(function(a, b) {
          var x = a.item;
          var y = b.item;
          if (x.in_viewport !== y.in_viewport) return x.in_viewport ? -1 : 1;
          if (Math.abs(x.y - y.y) > 12) return x.y - y.y;
          return x.x - y.x;
        });

        for (var i = 0; i < items.length; i++) {
          var ref = 'e' + (i + 1);
          items[i].item.ref = ref;
          try { items[i].el.setAttribute(REF_ATTR, ref); } catch (e) {}
        }

        var elementMap = {};
        for (var j = 0; j < items.length; j++) {
          elementMap[items[j].item.ref] = { el: items[j].el, ox: items[j].ox, oy: items[j].oy, doc: items[j].doc };
        }
        try {
          globalThis[STATE_KEY] = {
            snapshotId: SNAPSHOT_ID,
            elements: elementMap,
            viewport: { width: vw, height: vh }
          };
        } catch (e) {
          window[STATE_KEY] = { snapshotId: SNAPSHOT_ID, elements: elementMap, viewport: { width: vw, height: vh } };
        }

        var total = items.length;
        var start = Math.min(OFFSET, total);
        var end = Math.min(start + LIMIT, total);
        var page = [];
        for (var p = start; p < end; p++) page.push(items[p].item);
        var docEl = document.documentElement;
        var body = document.body;
        var pageHeight = Math.max(body ? body.scrollHeight : 0, docEl ? docEl.scrollHeight : 0);
        var pageWidth = Math.max(body ? body.scrollWidth : 0, docEl ? docEl.scrollWidth : 0);
        var crossCount = 0;
        for (var f = 0; f < iframes.length; f++) if (iframes[f].cross_origin) crossCount += 1;

        return JSON.stringify({
          ok: true,
          value: {
            snapshot_id: SNAPSHOT_ID,
            scope: SCOPE,
            viewport_width: vw,
            viewport_height: vh,
            scroll_x: Math.round(window.scrollX || window.pageXOffset || 0),
            scroll_y: Math.round(window.scrollY || window.pageYOffset || 0),
            scroll_width: Math.round(pageWidth),
            scroll_height: Math.round(pageHeight),
            document_width: Math.round(pageWidth),
            document_height: Math.round(pageHeight),
            url: clean(location.href, 320),
            title: clean(document.title, 100),
            total: total,
            offset: start,
            next_offset: end < total ? end : null,
            truncated: end < total || scanTruncated,
            cross_origin_frames: crossCount,
            elements: page,
            iframes: iframes
          }
        });
    """.trimIndent()
}

/**
 * 工具参数里的选择器解析结果。
 *
 * - [Css]：普通 CSS，原样交给既有脚本；
 * - [SnapshotRef]：`@e12` / `e12` 形式的快照编号，必须回页面确认还指着同一个元素；
 * - [Invalid]：看着像编号却写错了，直接回可读错误，不猜。
 */
internal sealed interface BrowserSelectorResolution {
    data class Css(val selector: String) : BrowserSelectorResolution
    data class SnapshotRef(val ref: String) : BrowserSelectorResolution
    data class Invalid(val message: String) : BrowserSelectorResolution
}

/** [BrowserRefSelector.probeScript] 的页内结果：编号是否还能用、是不是主文档里的元素。 */
internal data class BrowserRefProbe(
    val ref: String,
    val found: Boolean,
    val inMainDocument: Boolean,
    val via: String,
    val retagged: Boolean,
    val snapshotId: String?,
    val tag: String?,
)

/**
 * 把语义快照的 `[e12]` 编号翻成真实元素定位，供 click / type / get_text 等动作复用。
 *
 * 编号只在"最近一次 snapshot 打下的 `data-eta-ref` 属性 + 页面内存登记"里有效：
 * 页面重新渲染、换页或又拍了一次快照之后编号就会过期。此时必须回可读错误让模型重新 snapshot，
 * 绝不静默退化成整页操作——点到不可预期的位置比直接报错危险得多。
 *
 * 纯 Kotlin，没有 Android/WebView 依赖，可单测；页内那半截逻辑见 [probeScript]。
 */
internal object BrowserRefSelector {
    /** `@e12`、`e12`、`E12` 都是编号；`#e12`、`.e12`、`e12[type=text]` 仍是 CSS。 */
    private val REF_PATTERN = Regex("^@?[eE][0-9]{1,4}$")

    /**
     * 解析工具参数里的选择器写法。
     *
     * `@` 开头但不是合法编号（`@`、`@e`、`@button`）判为 [BrowserSelectorResolution.Invalid]：
     * `@` 不是合法的 CSS 选择器起始符，说明模型想按编号操作却写错了。
     */
    fun resolve(raw: String?): BrowserSelectorResolution {
        val token = raw?.trim().orEmpty()
        if (token.isEmpty()) {
            return BrowserSelectorResolution.Invalid("缺少 CSS selector 或快照编号（如 @e12）")
        }
        if (REF_PATTERN.matches(token)) return BrowserSelectorResolution.SnapshotRef(normalizeRef(token))
        if (token.startsWith("@")) {
            return BrowserSelectorResolution.Invalid(
                "快照编号格式无效：$token；请使用 snapshot 返回的编号，例如 selector=\"@e12\" 或 ref=\"e12\""
            )
        }
        return BrowserSelectorResolution.Css(token)
    }

    /** `@E003` → `e3`：编号统一成快照脚本实际写进 `data-eta-ref` 的形态。 */
    private fun normalizeRef(token: String): String {
        val digits = token.trimStart('@').trimStart('e', 'E').trimStart('0')
        return "e" + if (digits.isEmpty()) "0" else digits
    }

    /**
     * 编号对应的 CSS 属性选择器。
     *
     * 反斜杠与控制字符先处理、双引号再转义，保证编号永远待在一对引号里，
     * 拼进 JS/CSS 时不会把选择器拆成两段（选择器注入）。
     */
    fun attributeSelector(ref: String): String {
        val escaped = ref.filterNot(Char::isISOControl)
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
        return "[" + BrowserSemanticScripts.REF_ATTRIBUTE + "=\"" + escaped + "\"]"
    }

    /**
     * 页内探针：先按 `data-eta-ref` 属性找，再回落到内存登记的 Element。
     *
     * 元素还在、只是属性被页面框架重渲染掉了，就顺手把属性补写回去，后续脚本仍能用属性选择器定位。
     * 编号在拼进脚本前必须已经过 [resolve]/[attributeSelector] 校验，这里再兜一层 [require]。
     */
    fun probeScript(ref: String): String {
        require(!ref.startsWith("@") && REF_PATTERN.matches(ref)) { "invalid snapshot ref: $ref" }
        val refLiteral = JSONObject.quote(ref)
        return """
        var REF = $refLiteral;
        var ATTR = ${JSONObject.quote(BrowserSemanticScripts.REF_ATTRIBUTE)};
        var STATE_KEY = ${JSONObject.quote(BrowserSemanticScripts.STATE_GLOBAL)};
        var state = null;
        var el = null;
        var via = 'none';
        try { state = globalThis[STATE_KEY]; } catch (e) { state = null; }
        try { el = document.querySelector('[' + ATTR + '="' + REF + '"]'); } catch (e) { el = null; }
        if (el) via = 'attribute';
        if (!el) {
          var entry = state && state.elements ? state.elements[REF] : null;
          if (entry && entry.el) { el = entry.el; via = 'state'; }
        }
        var connected = !!el && el.isConnected === true;
        var inMain = false;
        var retagged = false;
        if (connected) {
          try { inMain = el.ownerDocument === document; } catch (e) { inMain = false; }
          if (inMain && via !== 'attribute') {
            try { el.setAttribute(ATTR, REF); retagged = true; } catch (e) { retagged = false; }
          }
        }
        var snapshotId = null;
        if (state && state.snapshotId) snapshotId = String(state.snapshotId);
        var tag = null;
        if (connected) { try { tag = String(el.tagName || '').toLowerCase(); } catch (e) { tag = null; } }
        return {
          ref: REF,
          found: connected,
          in_main_document: inMain,
          via: via,
          retagged: retagged,
          snapshot_id: snapshotId,
          tag: tag
        };
        """.trimIndent()
    }

    /** 解析 [probeScript] 的页内结果；字段缺失一律按"没找到"处理，不让解析异常冒到工具层。 */
    fun parseProbe(value: JSONObject?): BrowserRefProbe {
        if (value == null) return BrowserRefProbe("", false, false, "none", false, null, null)
        return BrowserRefProbe(
            ref = value.optString("ref", ""),
            found = value.optBoolean("found", false),
            inMainDocument = value.optBoolean("in_main_document", false),
            via = value.optString("via", "none"),
            retagged = value.optBoolean("retagged", false),
            snapshotId = value.optString("snapshot_id", "").takeIf { it.isNotBlank() },
            tag = value.optString("tag", "").takeIf { it.isNotBlank() },
        )
    }

    /** 编号过期时的可读错误：点名编号并要求重新 snapshot，不给"退回整页操作"的暗示。 */
    fun staleMessage(ref: String, snapshotId: String?): String =
        if (snapshotId.isNullOrBlank()) {
            "还没有可用的语义快照，无法按编号 $ref 操作；请先调用 snapshot 取得 [e1]…[eN] 编号"
        } else {
            "快照编号 $ref 已失效，请重新调用 snapshot 后再操作"
        }

    /** 编号指向子框架里的元素：主文档脚本定位不到，给出替代写法而不是硬点。 */
    fun frameMessage(ref: String): String =
        "快照编号 $ref 位于子框架（iframe）内，暂不能按编号操作；请改用 CSS selector 或 coordinate_x/coordinate_y"
}
