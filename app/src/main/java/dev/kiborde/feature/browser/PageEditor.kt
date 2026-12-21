package dev.kiborde.feature.browser

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import dev.kiborde.panel.InternalEditor
import org.json.JSONObject

/** Sends the keys to the focused text field of the web page. The page holds the text and caret. */
class PageEditor(private val session: BrowserSession) : InternalEditor {
    override val text: State<String> = mutableStateOf("")
    override val hint = ""
    override val compactPanel = false

    override fun insert(text: String) = session.editField("insert", text)
    override fun deleteBackward() = session.editField("delete")
    override fun deleteWordBackward() = session.editField("deleteWord")
    override fun moveCursor(delta: Int) = session.editField("move", delta)
    override fun onAction() = session.editField("enter")
}

/**
 * JavaScript that edits the focused field of a page the way a user would: the browser's own
 * editing commands fire the events that sites listen to and keep undo working.
 */
object PageScript {
    private val SOURCE = """
(function(op, arg) {
  var e = document.activeElement;
  while (e) {
    var inner = e.shadowRoot && e.shadowRoot.activeElement;
    if (!inner && e.tagName === 'IFRAME') {
      try { inner = e.contentDocument && e.contentDocument.activeElement; } catch (x) { inner = null; }
    }
    if (!inner) break;
    e = inner;
  }
  if (!e) return false;
  var input = e.tagName === 'INPUT' && /^(text|search|url|email|tel|password|number)$/.test(e.type);
  var area = e.tagName === 'TEXTAREA';
  if (!(e.isContentEditable || ((input || area) && !e.readOnly && !e.disabled))) return false;
  var doc = e.ownerDocument, win = doc.defaultView;
  function insert(t) {
    if (doc.execCommand('insertText', false, t) || e.isContentEditable) return;
    var proto = area ? win.HTMLTextAreaElement.prototype : win.HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(e, e.value + t);
    e.dispatchEvent(new win.Event('input', { bubbles: true }));
  }
  function key(type) {
    return e.dispatchEvent(new win.KeyboardEvent(type,
      { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true, composed: true }));
  }
  switch (op) {
    case 'check': e.scrollIntoView({ block: 'nearest' }); break;
    case 'blur': e.blur(); break;
    case 'insert': insert(arg); break;
    case 'delete': doc.execCommand('delete'); break;
    case 'deleteWord':
      if (win.getSelection().isCollapsed) win.getSelection().modify('extend', 'backward', 'word');
      doc.execCommand('delete');
      break;
    case 'move':
      for (var i = Math.abs(arg); i > 0; i--) {
        win.getSelection().modify('move', arg < 0 ? 'backward' : 'forward', 'character');
      }
      break;
    case 'enter':
      var go = key('keydown') && key('keypress');
      if (go && !input) doc.execCommand(area ? 'insertLineBreak' : 'insertParagraph');
      else if (go && e.form) {
        var button = e.form.querySelector('button:not([type]), [type=submit], [type=image]');
        if (button) button.click();
        else if (e.form.requestSubmit) e.form.requestSubmit();
        else e.form.submit();
      }
      key('keyup');
      break;
  }
  return true;
})""".trim()

    /** The script running [operation]; [argument] is a string, a number or null. */
    fun call(operation: String, argument: Any? = null): String {
        val arg = if (argument is String) quote(argument) else argument.toString()
        return "$SOURCE(${quote(operation)}, $arg)"
    }

    /** JSON string that is also valid in JavaScript engines older than ES2019. */
    private fun quote(s: String) = JSONObject.quote(s).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
}
