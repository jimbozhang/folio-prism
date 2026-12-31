/* App shell: state, header, navigation and the shared DOM helpers. */
const State = {
  portfolio: null,
  overview: null,
  view: 'overview',
  // The overview page hosts two modes: reading the current state and
  // simulating changes against it.
  overviewMode: 'view',
  // Ledger filters: type/institution/instrument are multi-selects where an
  // empty array means "all"; the tracked position is a single pair.
  ledger: {
    types: [],
    institutionIds: [],
    instrumentIds: [],
    keyword: '',
    trackedPosition: '',
  },
  // Simulator amounts, fixed at the first render after each data reload.
  simulate: null,
};

function el(tag, cls, text) {
  const node = document.createElement(tag);
  if (cls) node.className = cls;
  if (text !== undefined && text !== null) node.textContent = text;
  return node;
}

function clearNode(node) {
  while (node.firstChild) node.removeChild(node.firstChild);
}

let toastTimer = null;
function showToast(message, isError) {
  const toast = document.getElementById('toast');
  toast.textContent = message;
  toast.className = 'toast' + (isError ? ' error' : '');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { toast.className = 'toast hidden'; }, 3000);
}

function updateHeader() {
  const overview = State.overview;
  const asOf = document.getElementById('as-of');
  if (!overview) { asOf.textContent = ''; return; }
  const updated = overview.updatedAt
    ? Fmt.datePart(overview.updatedAt) + ' ' + Fmt.timePart(overview.updatedAt)
    : '尚未保存';
  asOf.textContent = '更新于 ' + updated +
    ' · 机构 ' + overview.counts.institutions +
    ' · 标的 ' + overview.counts.instruments +
    ' · 事件 ' + overview.counts.events;
}

function render() {
  const root = document.getElementById('app');
  clearNode(root);
  if (!State.overview || !State.portfolio) {
    root.appendChild(el('div', 'loading', '正在加载…'));
    return;
  }
  document.querySelectorAll('.tab').forEach(function (tab) {
    tab.classList.toggle('active', tab.dataset.view === State.view);
  });
  if (State.view === 'overview') OverviewView.render(root, State);
  else LedgerView.render(root, State);
}

async function reload() {
  const results = await Promise.all([Api.portfolio(), Api.overview()]);
  State.portfolio = results[0];
  State.overview = results[1];
  // Amounts may have moved after a quote refresh or data upload.
  State.simulate = null;
  updateHeader();
}

/** Publishes the topbar height so sticky content can sit right below it. */
function syncTopbarHeight() {
  const topbar = document.querySelector('.topbar');
  if (!topbar) return;
  document.documentElement.style.setProperty('--topbar-h', topbar.offsetHeight + 'px');
}

async function boot() {
  syncTopbarHeight();
  window.addEventListener('resize', syncTopbarHeight);
  document.querySelectorAll('.tab').forEach(function (tab) {
    tab.addEventListener('click', function () {
      if (State.view === tab.dataset.view) return;
      State.view = tab.dataset.view;
      render();
    });
  });

  // Data-backup dropdown: toggles on the trigger, closes on outside click,
  // Escape, or after choosing an item.
  const menuBtn = document.getElementById('data-menu-btn');
  const menu = document.getElementById('data-menu');
  function closeMenu() { menu.classList.add('hidden'); }
  menuBtn.addEventListener('click', function (e) {
    e.stopPropagation();
    menu.classList.toggle('hidden');
  });
  document.addEventListener('click', function (e) {
    if (!menu.contains(e.target)) closeMenu();
  });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') closeMenu();
  });
  menu.querySelectorAll('.menu-item').forEach(function (item) {
    item.addEventListener('click', closeMenu);
  });

  // Data file download: the server answers with Content-Disposition
  // attachment, so the browser saves it without leaving this page.
  document.getElementById('download-data').addEventListener('click', function () {
    window.location.href = '/api/download';
  });

  // Data file upload: only a file literally named folio-prism.json is
  // accepted; format compatibility is enforced server-side before the
  // on-device file is replaced.
  const uploadFile = document.getElementById('upload-file');
  document.getElementById('upload-data').addEventListener('click', function () {
    uploadFile.click();
  });
  uploadFile.addEventListener('change', async function () {
    const file = uploadFile.files && uploadFile.files[0];
    uploadFile.value = '';
    if (!file) return;
    if (file.name !== 'folio-prism.json') {
      showToast('上传文件名必须为 folio-prism.json', true);
      return;
    }
    let text;
    try {
      text = await file.text();
      JSON.parse(text);
    } catch (e) {
      showToast('文件内容不是有效的 JSON', true);
      return;
    }
    const btn = document.getElementById('upload-data');
    btn.disabled = true;
    btn.textContent = '上传中…';
    try {
      await Api.uploadData(text);
      await reload();
      showToast('数据已更新');
      render();
    } catch (err) {
      showToast(err.message, true);
    } finally {
      btn.disabled = false;
      btn.textContent = '上传数据';
    }
  });

  // Price history download: same attachment pattern as the data file.
  document.getElementById('download-history').addEventListener('click', function () {
    window.location.href = '/api/history/download';
  });

  // Price history upload: only a file literally named price-history.json is
  // accepted; format compatibility is enforced server-side before the
  // on-device file is replaced.
  const historyFile = document.getElementById('history-file');
  document.getElementById('upload-history').addEventListener('click', function () {
    historyFile.click();
  });
  historyFile.addEventListener('change', async function () {
    const file = historyFile.files && historyFile.files[0];
    historyFile.value = '';
    if (!file) return;
    if (file.name !== 'price-history.json') {
      showToast('上传文件名必须为 price-history.json', true);
      return;
    }
    let text;
    try {
      text = await file.text();
      JSON.parse(text);
    } catch (e) {
      showToast('文件内容不是有效的 JSON', true);
      return;
    }
    const btn = document.getElementById('upload-history');
    btn.disabled = true;
    btn.textContent = '上传中…';
    try {
      await Api.uploadPriceHistory(text);
      showToast('价格历史已更新');
    } catch (err) {
      showToast(err.message, true);
    } finally {
      btn.disabled = false;
      btn.textContent = '上传价格历史';
    }
  });

  // APK upload: the file is stored into /sdcard/Documents/folio-prism so the
  // phone can install a newer build straight from the workbench.
  const apkFile = document.getElementById('apk-file');
  document.getElementById('upload-apk').addEventListener('click', function () {
    apkFile.click();
  });
  apkFile.addEventListener('change', async function () {
    const file = apkFile.files && apkFile.files[0];
    apkFile.value = '';
    if (!file) return;
    if (!/\.apk$/i.test(file.name)) {
      showToast('请选择 .apk 安装包文件', true);
      return;
    }
    const btn = document.getElementById('upload-apk');
    btn.disabled = true;
    btn.textContent = '上传中…';
    try {
      const saved = await Api.uploadApk(file);
      showToast('APK 已保存：' + saved.fileName + '（' + Fmt.bytes(saved.sizeBytes) + '）');
    } catch (err) {
      showToast(err.message, true);
    } finally {
      btn.disabled = false;
      btn.textContent = '上传APK';
    }
  });

  try {
    await reload();
    render();
  } catch (err) {
    const root = document.getElementById('app');
    clearNode(root);
    root.appendChild(el('div', 'banner error', '加载失败：' + err.message));
  }
}

boot();
