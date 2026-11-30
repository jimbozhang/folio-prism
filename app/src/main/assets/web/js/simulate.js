/* 模拟计算：以当前各类资产金额为初始值，拖动滑块或直接输入金额，实时重算
 * 各类别的最低/目标/最高金额与占比。只在本页计算，不写回任何数据。 */
const SimulateView = (() => {
  const amountFmt = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 });
  const MAX_AMOUNT = 1e12;
  // Slider half-window as a fraction of the initial total assets. A smaller
  // window means the same mouse movement changes the amount more slowly.
  const SPEEDS = [
    { key: 'slow', label: '慢', factor: 0.01 },
    { key: 'medium', label: '中', factor: 0.05 },
    { key: 'fast', label: '快', factor: 0.20 },
  ];

  let sim = null;
  let refs = null;
  let allocHost = null;

  /** Copies the current snapshot amounts into an editable simulation state. */
  function ensureState(state) {
    if (state.simulate) return state.simulate;
    const categories = state.overview.categories.map(function (category) {
      return {
        id: category.id,
        name: category.name,
        color: category.color,
        specialRule: category.specialRule || null,
        targetPct: numOr(category.targetPct, 0),
        minPct: numOr(category.minPct, 0),
        maxPct: numOr(category.maxPct, 0),
        initial: numOr(category.valueCny, 0),
      };
    });
    const values = {};
    let total = 0;
    categories.forEach(function (category) {
      values[category.id] = category.initial;
      total += category.initial;
    });
    state.simulate = {
      categories: categories,
      values: values,
      initialTotal: total,
      speed: 'medium',
    };
    return state.simulate;
  }

  function render(root, state) {
    sim = ensureState(state);
    refs = {};

    const page = el('div', 'page');
    if (state.overview.hasMissingPrices) {
      page.appendChild(el('div', 'banner warn',
        '部分持仓缺少价格，初始金额可能不完整；可在右上角刷新行情后重试。'));
    }

    allocHost = el('div');
    page.appendChild(allocHost);
    page.appendChild(toolbar());

    const grid = el('div', 'sim-grid');
    sim.categories.forEach(function (category) {
      grid.appendChild(card(category));
    });
    page.appendChild(grid);
    root.appendChild(page);

    refresh();
  }

  function toolbar() {
    const bar = el('div', 'sim-toolbar');
    bar.appendChild(el('div', 'hint',
      '以当前金额为初始值。滑块在初始金额附近微调，大额调整可直接输入；' +
      '模拟只在本页计算，不会保存。'));

    const speed = el('label', 'sim-speed');
    speed.appendChild(el('span', 'label', '滑块速度'));
    const select = el('select', 'select');
    SPEEDS.forEach(function (option) {
      const item = el('option', null,
        option.label + '（±' + moneyText(speedHalf(option.factor)) + '）');
      item.value = option.key;
      select.appendChild(item);
    });
    select.value = sim.speed;
    select.addEventListener('change', function () {
      sim.speed = select.value;
      refresh();
    });
    speed.appendChild(select);
    bar.appendChild(speed);
    return bar;
  }

  function card(category) {
    const satellite = category.specialRule === 'satellite';
    const cardEl = el('div', 'cat-card sim-card');

    const head = el('div', 'cat-head');
    const line = el('div', 'cat-title-line');
    line.appendChild(colorDot(category.color));
    line.appendChild(el('span', 'cat-name', category.name));
    if (satellite) line.appendChild(el('span', 'sim-tag', '不计入再平衡'));
    const share = el('span', 'cat-share');
    line.appendChild(share);
    head.appendChild(line);
    cardEl.appendChild(head);

    const body = el('div', 'cat-body');
    const control = el('div', 'sim-control');
    const amountBox = el('label', 'sim-amount-wrap');
    amountBox.appendChild(el('span', 'currency', '¥'));
    const input = el('input', 'sim-amount');
    input.type = 'text';
    input.inputMode = 'decimal';
    input.autocomplete = 'off';
    input.spellcheck = false;
    input.setAttribute('aria-label', category.name + '金额');
    amountBox.appendChild(input);
    control.appendChild(amountBox);

    const sliderBox = el('div', 'sim-slider-box');
    const slider = el('input', 'sim-slider');
    slider.type = 'range';
    slider.step = 'any';
    slider.setAttribute('aria-label', category.name + '金额滑块');
    const sliderEnds = el('div', 'sim-slider-range');
    const rangeMin = el('span');
    const rangeMax = el('span');
    sliderEnds.appendChild(rangeMin);
    sliderEnds.appendChild(rangeMax);
    sliderBox.appendChild(slider);
    sliderBox.appendChild(sliderEnds);
    control.appendChild(sliderBox);

    const reset = el('button', 'btn ghost sim-reset', '重置');
    reset.type = 'button';
    reset.title = '恢复为当前金额';
    reset.addEventListener('click', function () {
      setValue(category.id, category.initial);
    });
    control.appendChild(reset);
    body.appendChild(control);

    const result = el('div', 'sim-result');
    body.appendChild(result);
    cardEl.appendChild(body);

    refs[category.id] = {
      share: share,
      input: input,
      slider: slider,
      rangeMin: rangeMin,
      rangeMax: rangeMax,
      reset: reset,
      result: result,
    };
    bind(category, input, slider);
    return cardEl;
  }

  function bind(category, input, slider) {
    slider.addEventListener('input', function () {
      setValue(category.id, Number(slider.value));
    });
    input.addEventListener('focus', function () {
      input.value = plainAmount(sim.values[category.id]);
    });
    input.addEventListener('input', function () {
      const parsed = parseAmount(input.value);
      if (parsed === null) return;
      setValue(category.id, parsed);
    });
    input.addEventListener('blur', function () {
      input.value = displayAmount(sim.values[category.id]);
    });
    input.addEventListener('keydown', function (event) {
      if (event.key === 'Enter') input.blur();
    });
  }

  function setValue(id, value) {
    if (!sim || !Number.isFinite(value)) return;
    const clamped = Math.min(Math.max(value, 0), MAX_AMOUNT);
    sim.values[id] = Math.round(clamped * 100) / 100;
    refresh();
  }

  /** Recomputes the whole simulation and syncs every card in place. */
  function refresh() {
    if (!sim) return;
    const model = SimModel.build(sim.categories, sim.values);
    const rows = {};
    model.categories.forEach(function (row) { rows[row.id] = row; });

    renderAllocation(model);
    sim.categories.forEach(function (category) {
      const ref = refs[category.id];
      if (!ref) return;
      renderResult(ref, rows[category.id]);
      syncControls(category, ref);
    });
  }

  /** Same card as the overview allocation bars, retitled and without navigation. */
  function renderAllocation(model) {
    clearNode(allocHost);
    allocHost.appendChild(allocationCard(model.categories, {
      title: '模拟配置',
    }));
  }

  function renderResult(ref, row) {
    ref.share.textContent = Fmt.percent(row.share);
    ref.share.className = 'cat-share' +
      (row.isSatellite ? '' : ' ' + (row.inRange ? 'in' : 'out'));
    clearNode(ref.result);

    if (row.isSatellite) {
      ref.result.appendChild(el('div', 'cat-meta',
        '占总资产 ' + Fmt.percent(row.share) + ' · 不计入再平衡'));
      return;
    }

    ref.result.appendChild(categoryRangeViz(row, { hideAxis: true }));

    const table = el('div', 'sim-thresholds');
    table.appendChild(thresholdRow('最低',
      Fmt.pctPoints(row.minPct, 1), row.minValueCny, row.gapToMinCny, true));
    table.appendChild(thresholdRow('目标',
      Fmt.pctPoints(row.targetPct, 1), row.targetValueCny, row.gapToTargetCny, null));
    table.appendChild(thresholdRow('最高',
      Fmt.pctPoints(row.maxPct, 1), row.maxValueCny, row.gapToMaxCny, false));
    ref.result.appendChild(table);
  }

  /** One min/target/max row: percent, dynamic amount and distance to it. */
  function thresholdRow(name, percent, amount, diff, goodWhenPositive) {
    const row = el('div', 'sim-threshold');
    row.appendChild(el('span', 'label', name));
    row.appendChild(el('span', 'pct', percent));
    row.appendChild(el('span', 'amt', moneyText(amount)));
    row.appendChild(el('span', 'diff ' + diffClass(diff, goodWhenPositive), exactDiffText(diff)));
    return row;
  }

  function exactDiffText(diff) {
    const value = Fmt.num(diff);
    if (value === null) return '--';
    if (value === 0) return '持平';
    return signedCny(value);
  }

  function syncControls(category, ref) {
    const value = sim.values[category.id];
    const bounds = sliderBounds(category);
    ref.slider.min = String(bounds.min);
    ref.slider.max = String(bounds.max);
    ref.slider.value = String(Math.min(Math.max(value, bounds.min), bounds.max));
    ref.rangeMin.textContent = moneyText(bounds.min);
    ref.rangeMax.textContent = moneyText(bounds.max);
    if (document.activeElement !== ref.input) {
      ref.input.value = displayAmount(value);
    }
    ref.reset.disabled = Math.abs(value - category.initial) < 0.005;
  }

  /**
   * The slider spans a small window centered on the category's initial amount.
   * A typed amount outside that window widens it so the thumb still matches
   * the amount; resetting restores the centered window.
   */
  function sliderBounds(category) {
    const value = sim.values[category.id];
    const half = speedHalf(speedFactor());
    return {
      min: Math.max(0, Math.min(category.initial - half, value)),
      max: Math.max(category.initial + half, value),
    };
  }

  /** Amount covered on each side of the slider; floored so empty data stays usable. */
  function speedHalf(factor) {
    return Math.max(sim.initialTotal * factor, 1000);
  }

  function speedFactor() {
    const speed = SPEEDS.find(function (option) { return option.key === sim.speed; });
    return (speed || SPEEDS[1]).factor;
  }

  function signedCny(value) {
    const sign = value > 0 ? '+' : value < 0 ? '-' : '';
    return sign + moneyText(Math.abs(value));
  }

  /** Simulated amounts are JS numbers; format them without float residue. */
  function moneyText(value) {
    const n = Fmt.num(value);
    return n === null ? '--' : '¥' + amountFmt.format(n);
  }

  function displayAmount(value) {
    return amountFmt.format(value);
  }

  function plainAmount(value) {
    return String(Math.round(value * 100) / 100);
  }

  function parseAmount(text) {
    const cleaned = String(text).replace(/[¥,\s]/g, '');
    if (cleaned === '' || !/^\d+(\.\d*)?$/.test(cleaned)) return null;
    const value = Number(cleaned);
    return Number.isFinite(value) ? value : null;
  }

  return { render: render };
})();
