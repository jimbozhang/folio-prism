/* 模拟计算：以当前各类资产金额为初始值，拖动分类卡范围条上的圆圈或直接
 * 输入金额，实时重算各类别的最低/目标/最高金额与占比。只在本页计算，
 * 不写回任何数据。 */
const SimulateView = (() => {
  const amountFmt = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 });
  const MAX_AMOUNT = 1e12;

  let sim = null;
  let refs = null;
  let allocHost = null;
  // Active marker drag: the frozen track window plus the residual
  // (base - value) that inverts a share back into an amount.
  let drag = null;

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
      rebalance: false,
    };
    return state.simulate;
  }

  /** The category that absorbs flows in rebalance mode, if it exists. */
  function cashCategory() {
    if (!sim) return null;
    return sim.categories.find(function (category) { return category.id === 'cash'; }) || null;
  }

  function render(root, state) {
    sim = ensureState(state);
    refs = {};
    drag = null;

    const page = el('div', 'page');
    if (state.overview.hasMissingPrices) {
      page.appendChild(el('div', 'banner warn',
        '部分持仓缺少价格，初始金额可能不完整；请在手机端刷新行情后重新加载页面。'));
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
    const hint = el('div', 'hint');
    bar.appendChild(hint);
    refs.hint = hint;

    const rebalance = el('button', 'btn ghost sim-rebalance-toggle', '调仓模式');
    rebalance.type = 'button';
    rebalance.title = '其他类别增减时现金反向变动，总金额保持不变';
    rebalance.hidden = !cashCategory();
    rebalance.addEventListener('click', toggleRebalance);
    bar.appendChild(rebalance);
    refs.rebalanceToggle = rebalance;

    const resetAll = el('button', 'btn ghost sim-reset-all', '全部还原');
    resetAll.type = 'button';
    resetAll.title = '所有类别恢复为当前金额';
    resetAll.addEventListener('click', resetAllValues);
    bar.appendChild(resetAll);
    refs.allReset = resetAll;
    return bar;
  }

  /**
   * Enters or leaves rebalance mode. Entering snaps cash so the total goes
   * back to the initial amount (cash cannot go negative, so an existing
   * overspend parks it at zero).
   */
  function toggleRebalance() {
    if (!sim) return;
    const cash = cashCategory();
    if (!cash) return;
    sim.rebalance = !sim.rebalance;
    if (sim.rebalance) {
      const others = sim.categories.reduce(function (sum, category) {
        return category.id === cash.id ? sum : sum + sim.values[category.id];
      }, 0);
      sim.values[cash.id] =
        Math.max(0, Math.round((sim.initialTotal - others) * 100) / 100);
    }
    refresh();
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

    const reset = el('button', 'btn ghost sim-reset', '重置');
    reset.type = 'button';
    reset.title = '恢复为当前金额';
    reset.addEventListener('click', function () {
      setValue(category.id, category.initial);
    });
    control.appendChild(reset);
    body.appendChild(control);

    // Scenario P&L against the current (initial) amount; hidden until changed.
    const delta = el('div', 'sim-delta hidden');
    body.appendChild(delta);

    const result = el('div', 'sim-result');
    body.appendChild(result);
    cardEl.appendChild(body);

    refs[category.id] = {
      share: share,
      input: input,
      reset: reset,
      delta: delta,
      result: result,
    };
    bind(category, input);
    return cardEl;
  }

  function bind(category, input) {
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
    if (sim.rebalance && cashCategory() && !isCashCategory(id)) {
      applyRebalancedChange(id, value);
      return;
    }
    const clamped = Math.min(Math.max(value, 0), MAX_AMOUNT);
    sim.values[id] = Math.round(clamped * 100) / 100;
    refresh();
  }

  function isCashCategory(id) {
    const cash = cashCategory();
    return !!cash && cash.id === id;
  }

  /**
   * Rebalance mode: setting a non-cash category moves the same delta into or
   * out of cash, so the total stays at the initial amount. Spending more cash
   * than available caps the category instead of letting cash go negative.
   */
  function applyRebalancedChange(id, target) {
    const cash = cashCategory();
    if (!cash) return;
    const current = sim.values[id];
    let value = Math.max(0, target);
    if (value > current) value = Math.min(value, current + sim.values[cash.id]);
    value = Math.round(Math.min(value, MAX_AMOUNT) * 100) / 100;
    const delta = value - current;
    sim.values[id] = value;
    sim.values[cash.id] = Math.round((sim.values[cash.id] - delta) * 100) / 100;
    refresh();
  }

  /** Restores every category to its initial amount. */
  function resetAllValues() {
    if (!sim) return;
    sim.categories.forEach(function (category) {
      sim.values[category.id] = category.initial;
    });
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
    if (refs.allReset) {
      refs.allReset.disabled = sim.categories.every(function (category) {
        return Math.abs(sim.values[category.id] - category.initial) < 0.005;
      });
    }
    syncToolbar();
  }

  function syncToolbar() {
    if (!sim || !refs) return;
    if (refs.hint) {
      refs.hint.textContent = sim.rebalance
        ? '调仓模式：调整其他类别时现金自动反向增减，总金额保持不变；现金金额只读。'
        : '以当前金额为初始值。拖动分类卡范围条上的圆圈微调金额，大额调整可直接输入；' +
          '模拟只在本页计算，不会保存。';
    }
    if (refs.rebalanceToggle) {
      const on = !!sim.rebalance;
      refs.rebalanceToggle.setAttribute('aria-pressed', on ? 'true' : 'false');
      refs.rebalanceToggle.classList.toggle('active', on);
    }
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

    // The range bar doubles as the slider: dragging its marker moves the
    // amount live. The window is frozen for the drag so the marker tracks
    // the pointer exactly. Cash is not draggable in rebalance mode: it is
    // the balancing bucket and follows the other categories.
    const scrubEnabled = !(sim.rebalance && isCashCategory(row.id));
    ref.result.appendChild(categoryRangeViz(row, {
      hideAxis: true,
      window: drag && drag.id === row.id ? drag.window : undefined,
      onScrub: scrubEnabled
        ? function (share, windowAtStart) {
          if (windowAtStart) startDrag(row, windowAtStart);
          scrubTo(row, share);
        }
        : undefined,
      onScrubEnd: scrubEnabled ? endDrag : undefined,
    }));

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

  /** Freezes the track window, the share denominator and the cash anchor for one drag. */
  function startDrag(row, windowAtStart) {
    const value = numOr(sim.values[row.id], 0);
    const cash = cashCategory();
    drag = {
      id: row.id,
      window: windowAtStart,
      residual: Math.max(0, numOr(row.base, 0) - value),
      base: numOr(row.base, 0),
      startValue: value,
      startCash: cash ? numOr(sim.values[cash.id], 0) : 0,
      rebalance: !!sim.rebalance,
    };
  }

  /**
   * Maps the share under the pointer back to an amount. Normally the share's
   * denominator moves with the value itself, so the inverse is
   * value = share * (base - value) / (1 - share): the rendered share then
   * lands exactly on the pointer. In rebalance mode the total is held
   * constant, so the denominator is fixed and the mapping is linear,
   * value = share * base; the delta flows out of or into cash.
   */
  function scrubTo(row, share) {
    if (!drag || drag.id !== row.id) return;
    const s = Math.max(0, Math.min(0.9999, share));
    if (drag.rebalance) {
      const cash = cashCategory();
      if (!cash) return;
      let value = Math.min(s * drag.base, drag.startValue + drag.startCash);
      value = Math.round(Math.max(0, value) * 100) / 100;
      sim.values[row.id] = value;
      sim.values[cash.id] =
        Math.round((drag.startCash - (value - drag.startValue)) * 100) / 100;
      refresh();
      return;
    }
    if (drag.residual <= 0) return;
    setValue(row.id, s * drag.residual / (1 - s));
  }

  function endDrag() {
    if (!drag) return;
    drag = null;
    refresh();
  }

  function syncControls(category, ref) {
    const value = sim.values[category.id];
    const locked = sim.rebalance && isCashCategory(category.id);
    if (document.activeElement !== ref.input) {
      ref.input.value = displayAmount(value);
    }
    // In rebalance mode cash follows the other categories, so it is not an input.
    ref.input.readOnly = locked;
    ref.input.title = locked ? '调仓模式下现金自动平衡' : '';
    ref.reset.disabled = locked || Math.abs(value - category.initial) < 0.005;
    syncDelta(category, ref, value);
  }

  /**
   * Scenario P&L against the current real amount: the difference and its
   * percentage, colored red for a gain and green for a loss like the app.
   * The percentage is skipped when there is no current amount to divide by.
   */
  function syncDelta(category, ref, value) {
    const diff = value - category.initial;
    if (Math.abs(diff) < 0.005) {
      ref.delta.textContent = '';
      ref.delta.className = 'sim-delta hidden';
      return;
    }
    const sign = diff > 0 ? '+' : '-';
    const amount = sign + '¥' + amountFmt.format(Math.abs(diff));
    const percent = category.initial > 0
      ? '（' + sign + Fmt.percent(Math.abs(diff) / category.initial, 1) + '）'
      : '';
    ref.delta.textContent = '较当前 ' + amount + percent;
    ref.delta.className = 'sim-delta ' + (diff > 0 ? 'gain' : 'loss');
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
