// The prelude of the plugin engine: the script that runs first in every plugin's context, before any of the plugin's
// own code, and builds the plugin's whole world. A bare context holds only the JavaScript language; this adds
// `whatcode`, `console` and timers, and nothing else. It never touches the device: every request goes to a queue
// that the app empties after each turn, checks against the plugin's permissions and answers.
//
// The app talks to the function this script returns, with a message batch (a JSON array) and a mode:
//   "message"   deliver the batch: init, permissions, reply, command, event, hook, tick
//   "drain"     hand back what the plugin wants done: {"calls":[...],"logs":[...],"wake":ms|null}
//   "rejection" a promise was rejected and nothing handled it
//
// Every call of the whatcode API gives a Promise that resolves (never rejects) to { ok: true, value } or
// { ok: false, error: { code, message, permission? } }, so that a plugin can prepare for every case.
(function () {
  'use strict';

  var API_VERSION = 1;
  var MAX_LOGS_PER_TURN = 500;
  var MAX_LOG_CHARS = 4000;
  var MAX_CALL_CHARS = 1024 * 1024;
  var MAX_TIMERS = 200;
  var MIN_DELAY = 10;

  var calls = [];
  var logs = [];
  var droppedLogs = 0;
  var nextCall = 1;
  var pending = new Map();
  var granted = new Set();
  var declared = new Set();
  var handlers = new Map();
  var listeners = new Map();
  var hooks = new Map();
  var uiAction = null;
  var uiPage = null;
  var configChanged = null;
  var timers = new Map();
  var nextTimer = 1;
  var started = false;

  // ---- results ----

  function ok(value) {
    return { ok: true, value: value === undefined ? null : value };
  }

  function fail(code, message, permission) {
    var error = { code: code, message: message };
    if (permission) error.permission = permission;
    return { ok: false, error: error };
  }

  // ---- the log ----

  function text(value) {
    if (typeof value === 'string') return value;
    if (value instanceof Error) return String(value.stack || value);
    if (value === undefined) return 'undefined';
    if (typeof value === 'function' || typeof value === 'symbol') return String(value);
    try {
      var json = JSON.stringify(value);
      return json === undefined ? String(value) : json;
    } catch (e) {
      try { return String(value); } catch (e2) { return '[object]'; }
    }
  }

  // thrown marks an error that the plugin did not log on purpose.
  function log(level, message, thrown) {
    if (logs.length >= MAX_LOGS_PER_TURN) { droppedLogs++; return; }
    if (message.length > MAX_LOG_CHARS) message = message.slice(0, MAX_LOG_CHARS) + '… (cut)';
    logs.push(thrown ? { l: level, m: message, e: true } : { l: level, m: message });
  }

  function logAll(level, args) {
    var parts = [];
    for (var i = 0; i < args.length; i++) parts.push(text(args[i]));
    log(level, parts.join(' '));
  }

  var console = {
    log: function () { logAll('info', arguments); },
    info: function () { logAll('info', arguments); },
    debug: function () { logAll('debug', arguments); },
    warn: function () { logAll('warn', arguments); },
    error: function () { logAll('error', arguments); },
  };

  // ---- calls to the app ----

  function call(method, args) {
    return new Promise(function (resolve) {
      var json;
      try {
        json = JSON.stringify(args === undefined ? {} : args);
      } catch (e) {
        resolve(fail('invalid_argument', 'The arguments of ' + method + ' cannot be sent: ' + (e && e.message)));
        return;
      }
      if (json === undefined) json = 'null';
      if (json.length > MAX_CALL_CHARS) {
        resolve(fail('invalid_argument', 'The arguments of ' + method + ' are too large.'));
        return;
      }
      var id = nextCall++;
      pending.set(id, resolve);
      calls.push('{"id":' + id + ',"m":' + JSON.stringify(method) + ',"a":' + json + '}');
    });
  }

  function reply(id, result) {
    var resolve = pending.get(id);
    if (!resolve) return;
    pending.delete(id);
    resolve(result);
  }

  // ---- editor calls and events ----

  function pick(options, args) {
    if (options && options.file !== undefined) args.file = options.file;
    if (options && options.version !== undefined) args.version = options.version;
    return args;
  }

  function subscribe(name, fn) {
    if (typeof fn !== 'function') return Promise.resolve(fail('invalid_argument', 'on() needs a function.'));
    var list = listeners.get(name);
    if (!list) listeners.set(name, list = []);
    // Kept before the app answers: the first event can arrive together with the answer.
    list.push(fn);
    return call('events.subscribe', { name: name }).then(function (result) {
      if (!result.ok) remove(name, fn);
      return result;
    });
  }

  function remove(name, fn) {
    var list = listeners.get(name);
    if (!list) return;
    var at = list.indexOf(fn);
    if (at >= 0) list.splice(at, 1);
    if (!list.length) listeners.delete(name);
  }

  function unsubscribe(name, fn) {
    if (fn === undefined) listeners.delete(name); else remove(name, fn);
    if (listeners.has(name)) return Promise.resolve(ok());
    return call('events.unsubscribe', { name: name });
  }

  function emit(name, event) {
    var list = listeners.get(name);
    if (!list) return;
    var failed = function (e) { log('error', 'A listener of "' + name + '" failed: ' + text(e), true); };
    list.slice().forEach(function (fn) {
      try {
        var result = fn(event);
        if (result && typeof result.then === 'function') result.then(undefined, failed);
      } catch (e) {
        failed(e);
      }
    });
  }

  // ---- before-hooks ----

  // A call that the app answers nothing to: the answer of a hook.
  function send(method, args) {
    var json = JSON.stringify(args);
    if (json.length > MAX_CALL_CHARS) throw new RangeError('The answer of the hook is too large.');
    calls.push('{"id":' + (nextCall++) + ',"m":' + JSON.stringify(method) + ',"a":' + json + '}');
  }

  function runHook(id, name, event) {
    var failed = function (e) {
      log('error', 'The "' + name + '" hook failed: ' + text(e), true);
      send('hooks.answer', { id: id, failed: true });
    };
    var answer = function (value) {
      try {
        send('hooks.answer', { id: id, result: value === undefined ? null : value });
      } catch (e) {
        failed(e);
      }
    };
    var fn = hooks.get(name);
    if (!fn) { answer(null); return; }
    try {
      var result = fn(event);
      if (result && typeof result.then === 'function') result.then(answer, failed);
      else answer(result);
    } catch (e) {
      failed(e);
    }
  }

  // ---- timers ----

  function addTimer(fn, delay, args, repeat) {
    if (typeof fn !== 'function') throw new TypeError('The first argument must be a function.');
    if (timers.size >= MAX_TIMERS) throw new RangeError('A plugin can have at most ' + MAX_TIMERS + ' timers.');
    var wait = Math.max(MIN_DELAY, Number(delay) || 0);
    var id = nextTimer++;
    timers.set(id, { fn: fn, args: args, due: Date.now() + wait, every: repeat ? wait : 0 });
    return id;
  }

  function runDueTimers() {
    var now = Date.now();
    var due = [];
    timers.forEach(function (t, id) { if (t.due <= now) due.push({ id: id, t: t }); });
    due.sort(function (a, b) { return a.t.due - b.t.due || a.id - b.id; });
    for (var i = 0; i < due.length; i++) {
      var entry = due[i];
      if (timers.get(entry.id) !== entry.t) continue;
      if (entry.t.every) entry.t.due = now + entry.t.every; else timers.delete(entry.id);
      try {
        entry.t.fn.apply(undefined, entry.t.args);
      } catch (e) {
        log('error', 'A timer failed: ' + text(e), true);
      }
    }
  }

  function nextWake() {
    var soonest = null;
    timers.forEach(function (t) { if (soonest === null || t.due < soonest) soonest = t.due; });
    return soonest === null ? null : Math.max(0, soonest - Date.now());
  }

  // ---- the whatcode API ----

  var whatcode = {
    api: API_VERSION,
    plugin: null,

    permissions: {
      // True while the permission is in force: declared, the plugin is on, and (for a slack one) its switch is on.
      // A risky permission is still asked about, on its first use, when the plugin calls something that needs it.
      has: function (name) { return granted.has(String(name)); },
    },

    commands: {
      // Gives the app the function that runs when the command is chosen. The command must be listed in plugin.json.
      register: function (id, handler) {
        id = String(id);
        if (typeof handler !== 'function') return Promise.resolve(fail('invalid_argument', 'register needs a function.'));
        if (!declared.has(id)) {
          return Promise.resolve(fail('not_declared', 'The command "' + id + '" is not listed in plugin.json.'));
        }
        handlers.set(id, handler);
        return call('commands.register', { id: id }).then(function (result) {
          if (!result.ok) handlers.delete(id);
          return result;
        });
      },
    },

    editor: {
      // The file being edited: { name, path, language, text, modified, length }. Needs editor.read.
      getActiveFile: function () { return call('editor.getActiveFile', {}); },
      // Every open file: [{ id, name, path, language, modified, readOnly, active }]. Needs editor.read with scope "open".
      getOpenFiles: function () { return call('editor.getOpenFiles', {}); },
      // { file, text, version, length } of the file being edited, or of the one with options.file. Needs editor.read.
      getText: function (options) { return call('editor.getText', pick(options, {})); },
      // { file, anchor, head, start, end, line, column, version, text }. Needs editor.read.
      getSelection: function (options) { return call('editor.getSelection', pick(options, {})); },
      // Selects from start to end (the cursor goes to end). Needs editor.edit.
      setSelection: function (start, end, options) { return call('editor.setSelection', pick(options, { start: start, end: end })); },
      // Makes [{ start, end, text }] as one undo step. With options.version it is refused if the file changed since.
      edit: function (edits, options) { return call('editor.edit', pick(options, { edits: edits })); },
      replaceSelection: function (value, options) { return call('editor.replaceSelection', pick(options, { text: value })); },
      // Shows a file of the open project, by its path from the project's folder, with the cursor at options.line and
      // options.column (from 1). Needs editor.navigate.
      open: function (path, options) {
        var o = options || {};
        return call('editor.open', { path: path, line: o.line, column: o.column });
      },
      // Puts the cursor of the file being edited at line and column (from 1). Needs editor.navigate.
      goToLine: function (line, column) { return call('editor.goToLine', { line: line, column: column }); },
      // Saves the file being edited, as the person's own save does. Needs editor.navigate.
      save: function () { return call('editor.save', {}); },
      // Draws { highlights: [{ start, end, kind }], gutter: [{ line, kind }], notes: [{ line, text, kind }] } on the file
      // being edited (or options.file), under a key of the plugin's own; a second call with the same key replaces the
      // first. Needs editor.decorate.
      decorate: function (key, marks, options) {
        var m = marks || {};
        return call('editor.decorate', pick(options, { key: key, highlights: m.highlights, gutter: m.gutter, notes: m.notes }));
      },
      // Takes away what was drawn under the key, or everything the plugin drew on the file when no key is given.
      undecorate: function (key, options) { return call('editor.undecorate', pick(options, key === undefined ? {} : { key: key })); },
      // Calls fn(event) each time the event happens. Needs editor.events. Ask at the top of the main script, so that
      // the event that started the plugin is not missed.
      on: function (name, fn) { return subscribe(String(name), fn); },
      off: function (name, fn) { return unsubscribe(String(name), fn); },
    },

    hooks: {
      // Calls fn(event) before the action happens: "file.save" and "text.edit" need editor.intercept, "command.run"
      // needs app.override. Return nothing to let it happen, { cancel: true, reason } to stop it, { edits: [...] } to
      // change a save or an edit (needs editor.edit), or { command: id } to run another command instead.
      // "completion.request" and "hover.request" (need editor.complete) are questions, not actions: return
      // { items: [{ label, insert?, detail?, kind? }] } to suggest words, or { text, title? } to explain the word at
      // event.offset. Everything plugins answer is used.
      on: function (name, fn) {
        name = String(name);
        if (typeof fn !== 'function') return Promise.resolve(fail('invalid_argument', 'on() needs a function.'));
        hooks.set(name, fn);
        return call('hooks.register', { name: name }).then(function (result) {
          if (!result.ok && hooks.get(name) === fn) hooks.delete(name);
          return result;
        });
      },
      off: function (name) {
        name = String(name);
        hooks.delete(name);
        return call('hooks.unregister', { name: name });
      },
    },

    ui: {
      // Panels in the sidebar and screens of their own, described as data and drawn by the app: { id, title, icon?, body }.
      // Needs ui.panels. A screen can instead be { id, title, page: 'ui/main.html' }, a page of the plugin's own in a
      // sandboxed web view, which also needs ui.webview.
      setPanel: function (spec) { return call('ui.setPanel', spec); },
      removePanel: function (id) { return call('ui.removePanel', { id: String(id) }); },
      setScreen: function (spec) { return call('ui.setScreen', spec); },
      removeScreen: function (id) { return call('ui.removeScreen', { id: String(id) }); },
      openScreen: function (id) { return call('ui.openScreen', { id: String(id) }); },
      // Sends data to the page of a screen that is open.
      postToPage: function (id, data) { return call('ui.postToPage', { id: String(id), data: data === undefined ? null : data }); },
      // A button in the row of keys above the keyboard: { id, label?, icon?, description, action? }. Needs ui.keys.
      setKey: function (spec) { return call('ui.setKey', spec); },
      removeKey: function (id) { return call('ui.removeKey', { id: String(id) }); },
      // An item in the status bar: { id, text, tooltip?, tone?, action?, priority? }. Needs ui.status.
      setStatus: function (spec) { return call('ui.setStatus', spec); },
      removeStatus: function (id) { return call('ui.removeStatus', { id: String(id) }); },
      // Small questions of the app's own, shown under the plugin's name. Need ui.panels. confirm gives true or false;
      // prompt and pick give the text, or null when cancelled.
      toast: function (text) { return call('ui.toast', { text: text }); },
      confirm: function (message, title) { return call('ui.confirm', { message: message, title: title }); },
      prompt: function (title, options) { return call('ui.prompt', { title: title, value: options && options.value, hint: options && options.hint }); },
      pick: function (title, items) { return call('ui.pick', { title: title, items: items }); },
      // fn({ action, kind, source, item, values }) when the person taps a button, key or item, or presses Done in a field;
      // values holds every field of the screen. Setting it again replaces the function.
      onAction: function (fn) { uiAction = typeof fn === 'function' ? fn : null; },
      // fn({ screen, data }) when the page of a screen sends a message.
      onPageMessage: function (fn) { uiPage = typeof fn === 'function' ? fn : null; },
    },

    // The files of the open project, by paths relative to its folder. read and list need fs.read, write and delete
    // need fs.write.
    fs: {
      read: function (path) { return call('fs.read', { path: path }); },
      list: function (path) { return call('fs.list', { path: path === undefined ? '' : path }); },
      write: function (path, text) { return call('fs.write', { path: path, text: text }); },
      delete: function (path) { return call('fs.delete', { path: path }); },
    },

    // Https requests to the sites plugin.json lists. Needs net.fetch.
    net: {
      fetch: function (url, options) {
        var o = options || {};
        return call('net.fetch', { url: url, method: o.method, headers: o.headers, body: o.body });
      },
    },

    // Runs one program, never a command line, after the person has read the whole command and said yes. Needs
    // terminal.run, and the program must be on the list in plugin.json.
    terminal: {
      run: function (options) {
        var o = options || {};
        return call('terminal.run', { program: o.program, args: o.args, cwd: o.cwd, timeoutMs: o.timeoutMs });
      },
    },

    // Plain text only. readText needs clipboard.read, writeText needs clipboard.write.
    clipboard: {
      readText: function () { return call('clipboard.readText', {}); },
      writeText: function (text) { return call('clipboard.writeText', { text: text }); },
    },

    // The repository at the top of the open project. Reading needs git.read; the rest needs git.write.
    git: {
      status: function () { return call('git.status', {}); },
      branches: function () { return call('git.branches', {}); },
      log: function (options) {
        var o = options || {};
        return call('git.log', { limit: o.limit, path: o.path });
      },
      diff: function (options) {
        var o = options || {};
        return call('git.diff', { path: o.path, staged: o.staged });
      },
      stage: function (paths) { return call('git.stage', { paths: paths }); },
      commit: function (message) { return call('git.commit', { message: message }); },
      push: function (options) {
        var o = options || {};
        return call('git.push', { remote: o.remote, branch: o.branch });
      },
    },

    // Passwords and tokens of the plugin, encrypted on the device. Needs secrets.
    secrets: {
      get: function (key) { return call('secrets.get', { key: key }); },
      set: function (key, value) { return call('secrets.set', { key: key, value: value }); },
      delete: function (key) { return call('secrets.delete', { key: key }); },
      keys: function () { return call('secrets.keys', {}); },
    },

    // Needs notifications.post.
    notifications: {
      post: function (notification) {
        var n = notification || {};
        return call('notifications.post', { key: n.key, title: n.title, text: n.text });
      },
      cancel: function (key) { return call('notifications.cancel', { key: key }); },
    },

    // What the plugin keeps: any JSON value under a text key, within a quota. It needs no permission.
    storage: {
      // The value of the key, or null when there is none.
      get: function (key) { return call('storage.get', { key: key }); },
      set: function (key, value) { return call('storage.set', { key: key, value: value }); },
      delete: function (key) { return call('storage.delete', { key: key }); },
      // The keys that start with prefix (all of them without one), in order.
      keys: function (prefix) { return call('storage.keys', { prefix: prefix === undefined ? '' : String(prefix) }); },
      clear: function () { return call('storage.clear', {}); },
    },

    // The plugin's own settings, as "settings" in plugin.json declares them; the app draws their page.
    config: {
      get: function (key) { return call('config.get', { key: key }); },
      all: function () { return call('config.all', {}); },
      set: function (key, value) { return call('config.set', { key: key, value: value }); },
      // fn(values) when the person changes a setting; values holds all of them.
      onChange: function (fn) { configChanged = typeof fn === 'function' ? fn : null; },
    },

    // The app's settings, by the sections a settings backup has. list and get need settings.read, set settings.write.
    settings: {
      // { section: { key: value } } of what was changed; anything not there is at its default.
      list: function () { return call('settings.list', {}); },
      get: function (section, key) { return call('settings.get', { section: section, key: key }); },
      // A value of null puts the setting back to its default.
      set: function (section, key, value) { return call('settings.set', { section: section, key: key, value: value }); },
    },

    log: {
      debug: function () { logAll('debug', arguments); },
      info: function () { logAll('info', arguments); },
      warn: function () { logAll('warn', arguments); },
      error: function () { logAll('error', arguments); },
    },
  };

  // ---- messages from the app ----

  function setGranted(names) {
    granted = new Set();
    if (Array.isArray(names)) for (var i = 0; i < names.length; i++) granted.add(String(names[i]));
  }

  function runCommand(id) {
    var handler = handlers.get(id);
    if (!handler) {
      log('warn', 'The command "' + id + '" was chosen, but the plugin has not registered a function for it.');
      return;
    }
    try {
      var result = handler();
      if (result && typeof result.then === 'function') {
        result.then(undefined, function (e) { log('error', 'The command "' + id + '" failed: ' + text(e), true); });
      }
    } catch (e) {
      log('error', 'The command "' + id + '" failed: ' + text(e), true);
    }
  }

  function callBack(fn, what, value) {
    if (!fn) return;
    try {
      var result = fn(value);
      if (result && typeof result.then === 'function') {
        result.then(undefined, function (e) { log('error', 'The handler of ' + what + ' failed: ' + text(e), true); });
      }
    } catch (e) {
      log('error', 'The handler of ' + what + ' failed: ' + text(e), true);
    }
  }

  function handle(message) {
    switch (message.t) {
      case 'action':
        callBack(uiAction, 'a screen action', {
          action: String(message.action), kind: String(message.kind), source: String(message.source),
          item: message.item === null || message.item === undefined ? null : String(message.item), values: message.values || {},
        });
        break;
      case 'config':
        callBack(configChanged, 'a settings change', message.values || {});
        break;
      case 'page':
        callBack(uiPage, 'a page message', { screen: String(message.screen), data: message.data });
        break;
      case 'init':
        if (started) return;
        started = true;
        whatcode.plugin = Object.freeze({
          id: String(message.plugin.id),
          name: String(message.plugin.name),
          version: String(message.plugin.version),
        });
        Object.freeze(whatcode);
        declared = new Set((message.commands || []).map(String));
        setGranted(message.granted);
        break;
      case 'permissions':
        setGranted(message.granted);
        break;
      case 'reply':
        reply(message.id, message.r);
        break;
      case 'event':
        emit(message.name, message.e);
        break;
      case 'hook':
        runHook(message.id, String(message.name), message.e);
        break;
      case 'command':
        runCommand(String(message.id));
        break;
      case 'tick':
        runDueTimers();
        break;
    }
  }

  function deliver(input) {
    var batch = JSON.parse(input);
    for (var i = 0; i < batch.length; i++) {
      try {
        handle(batch[i]);
      } catch (e) {
        log('error', 'A message from the app could not be handled: ' + text(e), true);
      }
    }
  }

  function drain() {
    if (droppedLogs > 0) {
      logs.push({ l: 'warn', m: droppedLogs + ' more messages were dropped because the plugin wrote too many at once.' });
      droppedLogs = 0;
    }
    var out = '{"calls":[' + calls.join(',') + '],"logs":' + JSON.stringify(logs) + ',"wake":' + JSON.stringify(nextWake()) + '}';
    calls = [];
    logs = [];
    return out;
  }

  // ---- the plugin's world ----

  function define(name, value) {
    Object.defineProperty(globalThis, name, { value: value, writable: false, configurable: false, enumerable: false });
  }

  Object.freeze(whatcode.permissions);
  Object.freeze(whatcode.commands);
  Object.freeze(whatcode.editor);
  Object.freeze(whatcode.hooks);
  Object.freeze(whatcode.ui);
  Object.freeze(whatcode.fs);
  Object.freeze(whatcode.net);
  Object.freeze(whatcode.terminal);
  Object.freeze(whatcode.clipboard);
  Object.freeze(whatcode.git);
  Object.freeze(whatcode.secrets);
  Object.freeze(whatcode.notifications);
  Object.freeze(whatcode.storage);
  Object.freeze(whatcode.config);
  Object.freeze(whatcode.settings);
  Object.freeze(whatcode.log);
  Object.freeze(console);
  Object.defineProperty(globalThis, 'whatcode', { value: whatcode, writable: false, configurable: false, enumerable: false });
  define('console', console);
  define('setTimeout', function (fn, delay) { return addTimer(fn, delay, Array.prototype.slice.call(arguments, 2), false); });
  define('setInterval', function (fn, delay) { return addTimer(fn, delay, Array.prototype.slice.call(arguments, 2), true); });
  define('clearTimeout', function (id) { timers.delete(id); });
  define('clearInterval', function (id) { timers.delete(id); });
  if (typeof globalThis.queueMicrotask !== 'function') {
    define('queueMicrotask', function (fn) { Promise.resolve().then(fn); });
  }

  return function (input, mode) {
    if (mode === 'message') { deliver(input); return ''; }
    if (mode === 'rejection') { log('error', 'A promise was rejected and nothing handled it: ' + input, true); return ''; }
    return drain();
  };
})()
