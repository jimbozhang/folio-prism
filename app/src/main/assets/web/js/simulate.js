/* 模拟计算：与概览共用同一页面与分类卡片，只把金额换成输入框、让范围条
 * 可拖动，实时重算各类别的最低/目标/最高金额与占比。只在本页计算，不写
 * 回任何数据。 */
const SimulateView = (() => {
  const MAX_AMOUNT = 1e12;

  let sim = null;
  let refs = null;
  let summaryHost = null;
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
        isCash: category.isCash === true,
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
    return sim.categories.find(function (category) { return category.isCash === true; }) || null;
  }

  /**
   * Fills the shared overview page with the simulation controls. The summary,
   * allocation card and category cards are the same widgets as the view mode;
   * each card only gains an amount input, a reset button and the delta line,
   * and its range bar becomes scrubbable.
   */
  function renderBody(page, state) {
    sim = ensureState(state);
    refs = {};
    drag = null;

    page.appendChild(toolbar());
    OverviewView.banners(page, state.overview);

    summaryHost = el('div');
    page.appendChild(summaryHost);
    allocHost = el('div');
    page.appendChild(allocHost);

    const model = SimModel.build(sim.categories, sim.values);
    const rows = {};
    model.categories.forEach(function (row) { rows[row.id] = row; });
    const total = numOr(model.totalValueCny, 0);

    const grid = el('div', 'cat-grid');
    sim.categories.forEach(function (category) {
      const cardRefs = {};
      refs[category.id] = cardRefs;
      grid.appendChild(categoryCard(rows[category.id], {
        total: total,
        positions: positionsOf(state.overview, category.id),
        refs: cardRefs,
        editable: {
          value: function () { return sim.values[category.id]; },
          onInput: function (value) { setValue(category.id, value); },
          onReset: function () { setValue(category.id, category.initial); },
        },
      }));
    });
    page.appendChild(grid);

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

    const resetAll = el('button', 'btn ghost sim-reset-all', '全部重置');
    resetAll.type = 'button';
    resetAll.title = '所有类别恢复为当前金额';
    resetAll.addEventListener('click', resetAllValues);
    bar.appendChild(resetAll);
    refs.allReset = resetAll;
    return bar;
  }

  /**
   * Enters or leaves rebalance mode. Current amounts are kept as they are;
   * from then on edits to other categories flow through cash.
   */
  function toggleRebalance() {
    if (!sim) return;
    const cash = cashCategory();
    if (!cash) return;
    sim.rebalance = !sim.rebalance;
    refresh();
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

    renderSummary(model);
    renderAllocation(model);
    sim.categories.forEach(function (category) {
      const ref = refs[category.id];
      if (!ref) return;
      renderCard(ref, rows[category.id], category);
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
        ? '调仓模式：调整其他类别时现金自动反向增减，总金额保持不变；直接调整现金则总额随之变化。'
        : '以当前金额为初始值。拖动分类卡范围条上的圆圈微调金额，大额调整可直接输入；' +
          '模拟只在本页计算，不会保存。';
    }
    if (refs.rebalanceToggle) {
      const on = !!sim.rebalance;
      refs.rebalanceToggle.setAttribute('aria-pressed', on ? 'true' : 'false');
      refs.rebalanceToggle.classList.toggle('active', on);
    }
  }

  /** Live summary card, rebuilt from the simulated totals. */
  function renderSummary(model) {
    const total = numOr(model.totalValueCny, 0);
    clearNode(summaryHost);
    summaryHost.appendChild(summaryCardFrom({
      total: model.totalValueCny,
      dividend: model.dividendValueCny,
      dividendShare: total > 0 ? model.dividendValueCny / total : null,
      portfolio: model.portfolioValueCny,
      portfolioShare: total > 0 ? model.portfolioValueCny / total : null,
      satellite: model.satelliteValueCny,
      satelliteShare: total > 0 ? model.satelliteValueCny / total : null,
    }));
  }

  /** Same allocation card as the view mode, fed with the simulated values. */
  function renderAllocation(model) {
    clearNode(allocHost);
    allocHost.appendChild(allocationCard(model.categories, {
      title: '模拟配置',
      onRowClick: function (categoryId) { OverviewView.focusCategory(categoryId); },
    }));
  }

  function renderCard(ref, row, category) {
    ref.share.textContent = Fmt.percent(row.share);
    ref.share.className = 'cat-share' +
      (row.isSatellite ? '' : ' ' + (row.inRange ? 'in' : 'out'));

    const value = sim.values[category.id];
    if (document.activeElement !== ref.input) {
      ref.input.value = displayAmount(value);
    }
    ref.reset.disabled = Math.abs(value - category.initial) < 0.005;
    renderDelta(ref, value, category.initial);
    ref.note.classList.toggle('hidden', Math.abs(value - category.initial) < 0.005);

    // The range bar doubles as the slider: dragging its marker moves the
    // amount live. The window is frozen for the drag so the marker tracks
    // the pointer exactly.
    clearNode(ref.vizHost);
    if (!row.isSatellite) {
      ref.vizHost.appendChild(categoryRangeViz(row, {
        window: drag && drag.id === row.id ? drag.window : undefined,
        onScrub: function (share, windowAtStart) {
          if (windowAtStart) startDrag(row, windowAtStart);
          scrubTo(row, share);
        },
        onScrubEnd: endDrag,
      }));
    }
  }

  /**
   * Scenario P&L against the current real amount: the difference and its
   * percentage, colored green for a gain and red for a loss, like the app.
   * The percentage is skipped when there is no current amount to divide by.
   */
  function renderDelta(ref, value, initial) {
    const diff = value - initial;
    if (Math.abs(diff) < 0.005) {
      ref.delta.textContent = '';
      ref.delta.className = 'sim-delta hidden';
      return;
    }
    const sign = diff > 0 ? '+' : '-';
    const amount = sign + '¥' + displayAmount(Math.abs(diff));
    const percent = initial > 0
      ? '（' + sign + Fmt.percent(Math.abs(diff) / initial, 1) + '）'
      : '';
    ref.delta.textContent = '较当前 ' + amount + percent;
    ref.delta.className = 'sim-delta ' + (diff > 0 ? 'gain' : 'loss');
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
      rebalance: !!sim.rebalance && !isCashCategory(row.id),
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

  return { renderBody: renderBody };
})();
