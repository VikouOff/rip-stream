// =====================================================
// streamrip-web — modern terminal frontend
// =====================================================

const output      = document.getElementById('output');
const screen      = document.getElementById('screen');
const input       = document.getElementById('input');
const promptLbl   = document.getElementById('prompt-label');
const statusDot   = document.getElementById('status-dot');
const statusText  = document.getElementById('status-text');
const modeText    = document.getElementById('mode-text');
const sessText    = document.getElementById('sess-text');
const clockEl     = document.getElementById('clock');
const optionsArea = document.getElementById('options-area');

// ====== login ======
const loginScreen = document.getElementById('login-screen');
const loginForm   = document.getElementById('login-form');
const loginBtn    = document.getElementById('login-btn');
const loginError  = document.getElementById('login-error');
const terminal    = document.getElementById('terminal');

let authToken = localStorage.getItem('sr_token') || null;
let currentUser = null;

function showLogin(errMsg) {
  terminal.style.display = 'none';
  loginScreen.style.display = 'flex';
  loginError.textContent = errMsg || '';
  setTimeout(() => document.getElementById('l-url').focus(), 50);
}

function showTerminal() {
  loginScreen.style.display = 'none';
  terminal.style.display = 'flex';
}

async function submitLogin(e) {
  e.preventDefault();
  loginError.textContent = '';
  loginBtn.disabled = true;
  loginBtn.textContent = 'CONNEXION...';
  try {
    const r = await fetch('/api/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        navidrome_url: document.getElementById('l-url').value.trim(),
        username:      document.getElementById('l-user').value.trim(),
        password:      document.getElementById('l-pass').value,
        arl:           document.getElementById('l-arl').value.trim(),
      }),
    });
    const data = await r.json().catch(() => ({}));
    if (!r.ok) {
      loginError.textContent = data.detail || ('Erreur ' + r.status);
      return;
    }
    authToken = data.token;
    currentUser = data.user;
    localStorage.setItem('sr_token', authToken);
    document.getElementById('l-pass').value = '';
    document.getElementById('l-arl').value = '';
    showTerminal();
    bootSequence();
    connect();
  } catch (err) {
    loginError.textContent = 'Serveur injoignable: ' + err.message;
  } finally {
    loginBtn.disabled = false;
    loginBtn.textContent = 'SE CONNECTER';
  }
}

loginForm.addEventListener('submit', submitLogin);

let ws = null;
let awaitingResponse = false;
let inputHistory = [];
let historyIdx = -1;

const sleep = (ms) => new Promise(r => setTimeout(r, ms));
const pad   = (n) => String(n).padStart(2, '0');

function scrollToBottom() { screen.scrollTop = screen.scrollHeight; }
function setStatus(text, cls) {
  statusText.textContent = text;
  statusDot.className = 'dot ' + (cls || 'idle');
}
function setMode(mode) { modeText.textContent = mode; }
function setPromptLabel(text) { promptLbl.textContent = text; }
function userPrompt() { return (currentUser || 'user') + '@streamrip:~$'; }
function setInputEnabled(on) {
  input.disabled = !on;
  if (on) input.focus();
}

function addLineInstant(text, type = 'info') {
  const div = document.createElement('div');
  div.className = 'line ' + type;
  div.textContent = text;
  output.appendChild(div);
  scrollToBottom();
  return div;
}

// Fast typewriter (chars batched, ~2-3ms each)
async function typewriteLine(text, type = 'info', speed = 2) {
  if (!text) { addLineInstant('', type); return; }
  const div = document.createElement('div');
  div.className = 'line ' + type;
  output.appendChild(div);
  // chunked for speed: 4 chars at a time
  const chunk = 4;
  for (let i = 0; i < text.length; i += chunk) {
    div.textContent += text.slice(i, i + chunk);
    if ((i / chunk) % 4 === 0) scrollToBottom();
    await sleep(speed);
  }
  scrollToBottom();
  return div;
}

// Add CSS class for tag styling based on label content
function renderOptionLine(text) {
  const div = document.createElement('div');
  div.className = 'line info';
  // detect [ARTIST] [ALBUM] [TRACK] tag and style it
  const m = text.match(/^(\d+\.\s*)\[(ARTIST|ALBUM|TRACK)\]\s*(.*)$/);
  if (m) {
    const num = document.createElement('span');
    num.className = 'num';
    num.textContent = m[1];
    div.appendChild(num);
    const tag = document.createElement('span');
    tag.className = 'tag ' + m[2].toLowerCase();
    tag.textContent = m[2];
    div.appendChild(tag);
    div.appendChild(document.createTextNode(m[3]));
  } else {
    div.textContent = '  ' + text;
  }
  output.appendChild(div);
  scrollToBottom();
}

// ====== options ======
function clearOptions() { optionsArea.innerHTML = ''; }

function renderOptions(options) {
  clearOptions();
  options.forEach((opt, idx) => {
    const div = document.createElement('div');
    div.className = 'option';
    const m = opt.match(/^(\d+)\.\s*(.*)$/);
    if (m) {
      const num = document.createElement('span');
      num.className = 'num';
      num.textContent = m[1] + '.';
      div.appendChild(num);
      const rest = document.createElement('span');
      // detect tag
      const tagMatch = m[2].match(/^\[(ARTIST|ALBUM|TRACK)\]\s*(.*)$/);
      if (tagMatch) {
        const tag = document.createElement('span');
        tag.className = 'tag ' + tagMatch[1].toLowerCase();
        tag.textContent = tagMatch[1];
        rest.appendChild(tag);
        rest.appendChild(document.createTextNode(tagMatch[2]));
      } else {
        rest.textContent = m[2];
      }
      div.appendChild(rest);
    } else {
      div.textContent = opt;
    }
    div.dataset.idx = idx;
    div.addEventListener('click', () => selectOption(idx));
    optionsArea.appendChild(div);
  });
}

function selectOption(idx) {
  const opts = optionsArea.querySelectorAll('.option');
  if (idx < 0 || idx >= opts.length) return;
  const numEl = opts[idx].querySelector('.num');
  input.value = numEl ? numEl.textContent.replace(/\D/g, '') : opts[idx].textContent;
  clearOptions();
  submitInput();
}

// ====== input handling ======
function submitInput() {
  const value = input.value;
  if (!awaitingResponse) return;
  const echo = document.createElement('div');
  echo.className = 'line info';
  echo.textContent = promptLbl.textContent + ' ' + value;
  output.appendChild(echo);
  input.value = '';
  if (value.trim()) {
    inputHistory.push(value);
    if (inputHistory.length > 100) inputHistory.shift();
  }
  historyIdx = inputHistory.length;
  awaitingResponse = false;
  setInputEnabled(false);
  setMode('working');
  clearOptions();
  ws.send(JSON.stringify({ type: 'response', value: value }));
}

input.addEventListener('keydown', (e) => {
  if (!awaitingResponse) return;
  if (e.key === 'Enter') {
    e.preventDefault();
    submitInput();
  } else if (e.key === 'ArrowUp') {
    e.preventDefault();
    if (inputHistory.length === 0) return;
    historyIdx = Math.max(0, historyIdx - 1);
    input.value = inputHistory[historyIdx] || '';
  } else if (e.key === 'ArrowDown') {
    e.preventDefault();
    historyIdx = Math.min(inputHistory.length, historyIdx + 1);
    input.value = inputHistory[historyIdx] || '';
  } else if (e.key.toLowerCase() === 'l' && e.ctrlKey) {
    e.preventDefault();
    output.innerHTML = '';
  }
});

// ====== message dispatch ======
async function handleMessage(msg) {
  switch (msg.type) {
    case 'logo':
      await typewriteLine(msg.text, 'logo', 1);
      break;
    case 'info':
    case 'success':
    case 'error':
      await typewriteLine(msg.text, msg.type, 2);
      break;
    case 'progress':
      addLineInstant(msg.text, 'progress');
      break;
    case 'prompt':
      await typewriteLine(msg.text, 'prompt', 2);
      if (msg.options && msg.options.length) {
        for (const opt of msg.options) {
          renderOptionLine(opt);
          await sleep(8);
        }
      }
      awaitingResponse = true;
      setInputEnabled(true);
      setMode('input');
      if (msg.options && msg.options.length) {
        setPromptLabel('❯');
      } else {
        setPromptLabel(userPrompt());
      }
      break;
    default:
      addLineInstant(JSON.stringify(msg), 'info');
  }
  scrollToBottom();
}

// ====== message queue ======
const msgQueue = [];
let processing = false;

async function processQueue() {
  if (processing) return;
  processing = true;
  while (msgQueue.length) {
    const msg = msgQueue.shift();
    try { await handleMessage(msg); }
    catch (e) { console.error('handleMessage error', e); }
  }
  processing = false;
}

function enqueueMessage(msg) {
  msgQueue.push(msg);
  processQueue();
}

// ====== boot sequence ======
async function bootSequence() {
  setMode('boot');
  const lines = [
    ['streamrip-web v1.0', 'system'],
    ['streamrip CLI v2.1.0 ready', 'boot'],
    ['deezer search api connected', 'boot'],
    ['spotify embed scraper ready', 'boot'],
    ['navidrome watcher @ /music/FLAC', 'boot'],
    ['connecting to backend ws://5050', 'boot'],
  ];
  for (const [text, type] of lines) {
    await typewriteLine(text, type, 2);
    await sleep(40);
  }
}

// ====== clock ======
function tickClock() {
  const d = new Date();
  clockEl.textContent = `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}
setInterval(tickClock, 1000);
tickClock();

// ====== WebSocket ======
const dlBar = document.getElementById('downloads-bar');

function handleDownloadMsg(msg) {
  const tid = msg.task_id;
  let el = dlBar.querySelector(`[data-task-id="${tid}"]`);

  if (msg.type === 'download_start') {
    if (el) dlBar.removeChild(el);
    el = document.createElement('div');
    el.className = 'dl-task';
    el.dataset.taskId = tid;
    el.innerHTML = `
      <span class="dl-icon">${msg.kind === 'artist' ? '♫' : msg.kind === 'album' ? '◉' : '♪'}</span>
      <span class="dl-name">${escapeHtml(msg.name)}</span>
      <div class="dl-bar-container"><div class="dl-bar-fill" style="width:0%"></div></div>
      <span class="dl-stats">0/${msg.total}</span>
    `;
    dlBar.appendChild(el);
    return;
  }

  if (msg.type === 'download_progress') {
    if (!el) {
      el = document.createElement('div');
      el.className = 'dl-task';
      el.dataset.taskId = tid;
      el.innerHTML = `
        <span class="dl-icon">${msg.kind === 'artist' ? '♫' : msg.kind === 'album' ? '◉' : '♪'}</span>
        <span class="dl-name">${escapeHtml(msg.name)}</span>
        <div class="dl-bar-container"><div class="dl-bar-fill" style="width:0%"></div></div>
        <span class="dl-stats">0/${msg.total}</span>
      `;
      dlBar.appendChild(el);
    }
    const pct = msg.total > 0 ? Math.round((msg.completed / msg.total) * 100) : 0;
    el.querySelector('.dl-bar-fill').style.width = pct + '%';
    el.querySelector('.dl-stats').textContent = `${msg.completed}/${msg.total}`;
    if (msg.current) {
      el.title = msg.current;
    }
    return;
  }

  if (msg.type === 'download_complete') {
    if (el) {
      el.classList.add('completed');
      el.querySelector('.dl-bar-fill').style.width = '100%';
      const failStr = msg.failed > 0 ? ` (${msg.failed} failed)` : '';
      el.querySelector('.dl-stats').textContent = `${msg.completed}/${msg.total} done${failStr}`;
      addLineInstant(`Download complete: ${msg.name} (${msg.completed}/${msg.total})`, 'success');
      setTimeout(() => { if (el && el.parentNode) el.parentNode.removeChild(el); }, 10000);
    } else {
      addLineInstant(`Download complete: ${msg.name} (${msg.completed}/${msg.total})`, 'success');
    }
    return;
  }
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
}

function connect() {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  setStatus('CONNECT', 'idle');
  ws = new WebSocket(`${proto}://${location.host}/ws?token=${encodeURIComponent(authToken)}`);

  ws.onopen = () => {
    setStatus('LIVE', 'live');
    setMode('ready');
    sessText.textContent = currentUser || '—';
    setPromptLabel(userPrompt());
  };

  ws.onmessage = (e) => {
    try {
      const msg = JSON.parse(e.data);
      if (msg.type === 'download_start' || msg.type === 'download_progress' || msg.type === 'download_complete') {
        handleDownloadMsg(msg);
      } else {
        enqueueMessage(msg);
      }
    } catch (err) {
      addLineInstant('Invalid message: ' + e.data, 'error');
    }
  };

  ws.onclose = (event) => {
    setStatus('DEAD', 'dead');
    setMode('disconnected');
    setInputEnabled(false);
    awaitingResponse = false;
    if (event.code === 4001) {
      localStorage.removeItem('sr_token');
      authToken = null;
      showLogin('Session expirée ou invalide — reconnecte-toi.');
    } else {
      addLineInstant('=== connection closed — reload page ===', 'error');
    }
  };

  ws.onerror = () => { setStatus('ERR', 'dead'); };
}

// ====== focus + shortcuts ======
document.addEventListener('click', () => { if (awaitingResponse) input.focus(); });
document.addEventListener('keydown', (e) => {
  if (e.ctrlKey && e.key.toLowerCase() === 'l') {
    e.preventDefault();
    output.innerHTML = '';
  }
  if (awaitingResponse) input.focus();
});

// ====== boot ======
(async () => {
  tickClock();
  if (authToken) {
    try {
      const r = await fetch('/api/verify', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ token: authToken }),
      });
      if (r.ok) {
        const d = await r.json();
        currentUser = d.user;
        showTerminal();
        await bootSequence();
        connect();
        return;
      }
      localStorage.removeItem('sr_token');
      authToken = null;
    } catch (e) { /* serveur injoignable → login */ }
  }
  showLogin();
})();
