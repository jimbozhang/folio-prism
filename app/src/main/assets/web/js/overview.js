/* 概览：总资产、资产配置、分类卡片（范围条/阈值/偏离/持仓）。 */
const OverviewView = {

  render(root, state) {
    const overview = state.overview;
    const page = el('div', 'page');

    this.banners(page, overview);
    page.appendChild(this.summaryCard(overview));
    const self = this;
    page.appendChild(allocationCard(overview.categories, {
      onRowClick: function (categoryId) { self.focusCategory(categoryId); },
      paddedAmounts: true,
    }));
    overview.categories.forEach(function (category) {
      page.appendChild(this.categoryCard(overview, category));
    }, this);
    root.appendChild(page);
  },

  banners(page, overview) {
    if (overview.hasMissingPrices) {
      page.appendChild(el('div', 'banner warn',
        '部分持仓缺少价格，金额与占比可能不完整；请在手机端刷新行情后重新加载页面。'));
    }
    if (overview.quote && overview.quote.failures.length > 0) {
      const banner = el('div', 'banner warn');
      banner.appendChild(el('div', null, '部分行情获取失败：'));
      const list = el('ul');
      overview.quote.failures.slice(0, 5).forEach(function (failure) {
        const label = failure.name || failure.code || failure.instrumentId || '未知标的';
        list.appendChild(el('li', null, label + '：' + failure.message));
      });
      banner.appendChild(list);
      page.appendChild(banner);
    }
  },

  summaryCard(overview) {
    const card = el('div', 'card summary-card');
    card.appendChild(el('div', 'summary-label', '总资产'));
    card.appendChild(el('div', 'summary-total', Fmt.cny2(overview.totalValueCny)));
    card.appendChild(el('div', 'summary-divider'));
    const metrics = el('div', 'summary-metrics');
    metrics.appendChild(this.summaryMetric(
      '红利', Fmt.cny2(overview.dividendValueCny), Fmt.percent(overview.dividendShare)));
    metrics.appendChild(this.summaryMetric(
      '组合', Fmt.cny2(overview.portfolioValueCny), Fmt.percent(overview.portfolioShare)));
    if (overview.satelliteValueCny) {
      metrics.appendChild(this.summaryMetric(
        '卫星', Fmt.cny2(overview.satelliteValueCny), Fmt.percent(overview.satelliteShare)));
    }
    card.appendChild(metrics);
    return card;
  },

  summaryMetric(label, value, share) {
    const metric = el('div', 'summary-metric');
    metric.appendChild(el('div', 'label', label));
    metric.appendChild(el('div', 'value', value));
    metric.appendChild(el('div', 'sub', share));
    return metric;
  },

  /** Scrolls the target category card into view. */
  focusCategory(categoryId) {
    const card = document.getElementById('cat-' + categoryId);
    if (!card) return;
    card.scrollIntoView({ behavior: 'smooth', block: 'start' });
  },

  categoryCard(overview, category) {
    const satellite = isSatellite(category);
    const positions = overview.positions.filter(function (position) {
      return position.categoryId === category.id;
    });
    const card = el('div', 'cat-card');
    card.id = 'cat-' + category.id;

    const head = el('div', 'cat-head');
    const line = el('div', 'cat-title-line');
    line.appendChild(colorDot(category.color));
    line.appendChild(el('span', 'cat-name', category.name));
    line.appendChild(el('span',
      'cat-share' + (satellite ? '' : ' ' + (category.inRange ? 'in' : 'out')),
      Fmt.percent(category.share)));
    head.appendChild(line);
    card.appendChild(head);

    const body = el('div', 'cat-body');
    const values = el('div', 'cat-values');
    const main = el('div');
    main.appendChild(el('div', 'cat-value', Fmt.cny2(category.valueCny)));
    if (satellite) {
      main.appendChild(el('div', 'cat-target', '占总资产 ' + Fmt.percent(category.share)));
    } else {
      main.appendChild(el('div', 'cat-target',
        '目标 ' + Fmt.cny2(category.targetValueCny) + ' · ' + Fmt.pctPoints(category.targetPct, 1)));
    }
    values.appendChild(main);
    values.appendChild(el('div', 'cat-range', satellite
      ? '不计入再平衡'
      : category.isCash
        ? '由其他类别推导'
        : '区间 ' + Fmt.pctPoints(category.minPct, 1) + ' – ' + Fmt.pctPoints(category.maxPct, 1)));
    body.appendChild(values);

    const usd = usdSubtotal(positions);
    if (usd !== null) {
      body.appendChild(el('div', 'cat-meta', '美元资产 ' + Fmt.native2(usd, 'USD')));
    }
    if (category.incomplete) {
      body.appendChild(el('div', 'cat-meta bad', '部分价格缺失，估值不完整'));
    }

    if (!satellite) body.appendChild(categoryRangeViz(category));

    const details = el('div', 'cat-details');
    if (positions.length === 0) {
      details.appendChild(el('div', 'cat-empty', '该类别暂无持仓'));
    } else {
      details.appendChild(this.positionsTable(overview, positions));
    }
    body.appendChild(details);

    card.appendChild(body);
    return card;
  },

  positionsTable(overview, positions) {
    const total = numOr(overview.totalValueCny, 0);
    const wrap = el('div', 'table-wrap');
    const table = el('table', 'table pos-table');

    const head = el('thead');
    const headRow = el('tr');
    ['机构', '代码', '名称', '数量', '单价', '市值', '占比'].forEach(function (label, index) {
      headRow.appendChild(el('th', index >= 3 ? 'num' : null, label));
    });
    head.appendChild(headRow);
    table.appendChild(head);

    const body = el('tbody');
    positions.forEach(function (position) {
      const row = el('tr');
      row.appendChild(el('td', 'pos-broker', position.institutionName));
      row.appendChild(el('td', 'pos-code', position.instrumentCode || '—'));
      row.appendChild(el('td', 'pos-name', position.instrumentName));

      if (position.kind === 'cash') {
        row.appendChild(el('td', 'num', Fmt.native2(position.quantity, position.currency)));
        row.appendChild(el('td', 'num', '—'));
      } else {
        row.appendChild(el('td', 'num', Fmt.quantity2(position.quantity) + ' ' + position.unit));
        row.appendChild(el('td', 'num',
          position.price === null ? '--' : Fmt.native2(position.price, position.currency)));
      }

      const valueCell = el('td', 'num');
      if (position.valueCny === null) {
        valueCell.appendChild(el('span', 'pos-missing', '缺价'));
      } else if (position.kind === 'quoted' && !isCny(position.currency)) {
        // Foreign assets show their native market value only, like the app.
        const nativeValue = Fmt.mul(position.quantity, position.price);
        valueCell.appendChild(el('span', null,
          nativeValue === null ? '--' : Fmt.native2(nativeValue, position.currency)));
      } else {
        valueCell.appendChild(el('span', null, Fmt.cny2(position.valueCny)));
      }
      row.appendChild(valueCell);

      row.appendChild(el('td', 'num',
        position.valueCny === null || total <= 0
          ? '--'
          : Fmt.percent(numOr(position.valueCny, 0) / total)));
      body.appendChild(row);
    });
    table.appendChild(body);
    wrap.appendChild(table);
    return wrap;
  },

};

/**
 * Allocation bars: share against the target band for each category.
 * Satellite categories follow the strategy rows with a fill only: no target
 * band or target line. The overview passes a row click handler that expands
 * the matching card; the simulation tab reuses the card without navigation.
 */
function allocationCard(categories, options) {
  const opts = options || {};
  const amountText = opts.paddedAmounts ? Fmt.cny2 : Fmt.cny;
  const card = el('div', 'card');
  const title = el('h2', 'card-title', opts.title || '资产配置');
  card.appendChild(title);
  const list = el('div', 'alloc-list');
  const scale = overviewScale(categories);

  categories.forEach(function (category) {
    const satellite = isSatellite(category);
    const row = el('div', 'alloc-row');
    if (opts.onRowClick) {
      row.title = '点击定位到分类卡片';
      row.addEventListener('click', function () { opts.onRowClick(category.id); });
    }

    const name = el('div', 'alloc-name');
    name.appendChild(colorDot(category.color));
    name.appendChild(el('span', 'nm', category.name));
    if (!satellite && !category.isCash) {
      name.appendChild(el('span', 'target',
        Fmt.pctPoints(category.minPct, 1) + '–' + Fmt.pctPoints(category.maxPct, 1)));
    }
    row.appendChild(name);

    const amounts = el('div', 'alloc-amounts');
    amounts.appendChild(el('div', 'current', amountText(category.valueCny)));
    if (!satellite) {
      amounts.appendChild(el('div', 'target', '目标 ' + amountText(category.targetValueCny)));
    }
    row.appendChild(amounts);

    const bar = el('div', 'alloc-bar');
    if (!satellite) {
      // Cash has no rule band: fill and target line only.
      if (!category.isCash) {
        const minPos = barPosition(category.visualMin, scale);
        const maxPos = barPosition(category.visualMax, scale);
        const zone = el('div', 'alloc-zone');
        zone.style.left = minPos + '%';
        zone.style.width = Math.max(0, maxPos - minPos) + '%';
        bar.appendChild(zone);

        [minPos, maxPos].forEach(function (position) {
          const mark = el('div', 'alloc-mark');
          mark.style.left = position + '%';
          bar.appendChild(mark);
        });
      }

      const fill = el('div', 'alloc-fill');
      fill.style.width = barPosition(category.visualShare, scale) + '%';
      fill.style.background = category.color || 'var(--gold)';
      bar.appendChild(fill);

      const target = el('div', 'alloc-target');
      target.style.left = barPosition(category.visualTarget, scale) + '%';
      bar.appendChild(target);
    } else {
      const fill = el('div', 'alloc-fill');
      fill.style.width = barPosition(category.visualShare, scale) + '%';
      fill.style.background = category.color || 'var(--gold)';
      bar.appendChild(fill);
    }
    row.appendChild(bar);

    const pcts = el('div', 'alloc-pcts');
    if (satellite) {
      pcts.appendChild(el('div', 'current muted', Fmt.percent(category.share)));
    } else {
      pcts.appendChild(el('div', 'current ' + (category.inRange ? 'in' : 'out'),
        Fmt.percent(category.share)));
      pcts.appendChild(el('div', 'target', Fmt.pctPoints(category.targetPct, 1)));
    }
    row.appendChild(pcts);

    list.appendChild(row);
  });

  card.appendChild(list);
  return card;
}

/**
 * Current-value callout, rule-band track and threshold axis for one category.
 * `options.hideAxis` omits the floating threshold columns; the simulation
 * tab uses it when values sit far outside the band and the columns would
 * collide, and prints the thresholds as rows instead.
 * `options.window` overrides the computed track window (the simulation tab
 * freezes it while dragging so the marker tracks the pointer exactly), and
 * `options.onScrub(share, window)` turns the track into a draggable bar that
 * reports the share under the pointer; `options.onScrubEnd()` fires on release.
 */
function categoryRangeViz(category, options) {
  const opts = options || {};
  const share = numOr(category.share, 0);
  // Cash has no rule band: the window wraps just the target and the current share.
  const isCash = category.isCash === true;
  const minShare = isCash ? null : numOr(category.minPct, 0) / 100;
  const maxShare = isCash ? null : numOr(category.maxPct, 0) / 100;
  const targetShare = numOr(category.targetPct, 0) / 100;
  const window = opts.window ||
    (isCash ? fitWindow(share, targetShare) : rangeWindow(share, minShare, maxShare));
  const position = function (value) { return window.position(value); };

  const viz = el('div', 'range-viz');

  const captionRow = el('div', 'range-caption-row');
  const caption = el('div', 'range-caption ' + (category.inRange ? 'in' : 'out'));
  caption.style.left = position(share) + '%';
  caption.appendChild(el('b', null, Fmt.percent(category.share)));
  caption.appendChild(el('span', null, Fmt.cnyCompact(category.valueCny)));
  captionRow.appendChild(caption);
  viz.appendChild(captionRow);

  const track = el('div', 'range-track');
  if (minShare !== null) {
    const minX = position(minShare);
    const maxX = position(maxShare);
    const outLeft = el('div', 'range-out');
    outLeft.style.left = '0%';
    outLeft.style.width = minX + '%';
    track.appendChild(outLeft);
    const zone = el('div', 'range-zone');
    zone.style.left = minX + '%';
    zone.style.width = Math.max(0, maxX - minX) + '%';
    track.appendChild(zone);
    const outRight = el('div', 'range-out');
    outRight.style.left = maxX + '%';
    outRight.style.right = '0%';
    track.appendChild(outRight);
    [minX, maxX].forEach(function (x) {
      const tick = el('div', 'range-tick');
      tick.style.left = x + '%';
      track.appendChild(tick);
    });
  }
  const target = el('div', 'range-target');
  target.style.left = position(targetShare) + '%';
  track.appendChild(target);
  const marker = el('div', 'range-marker ' + (category.inRange ? 'in' : 'out'));
  marker.style.left = position(share) + '%';
  track.appendChild(marker);
  if (opts.onScrub) bindScrub(track, window, opts);
  viz.appendChild(track);

  if (!opts.hideAxis) {
    const hasGoldPrice = category.goldMinPriceCnyPerGram !== null &&
      category.goldMinPriceCnyPerGram !== undefined;
    const axis = el('div', 'range-axis' + (hasGoldPrice ? ' with-price' : ''));
    if (minShare !== null) {
      axis.appendChild(axisColumn('最低', position(minShare),
        Fmt.pctPoints(category.minPct, 1), category.minValueCny,
        category.goldMinPriceCnyPerGram, category.gapToMinCny, true));
    }
    axis.appendChild(axisColumn('目标', position(targetShare),
      Fmt.pctPoints(category.targetPct, 1), category.targetValueCny,
      null, category.gapToTargetCny, null));
    if (minShare !== null) {
      axis.appendChild(axisColumn('最高', position(maxShare),
        Fmt.pctPoints(category.maxPct, 1), category.maxValueCny,
        category.goldMaxPriceCnyPerGram, category.gapToMaxCny, false));
    }
    viz.appendChild(axis);
  }

  const ends = el('div', 'axis-ends');
  ends.appendChild(el('span', null, Math.round(window.min * 100) + '%'));
  ends.appendChild(el('span', null, Math.round(window.max * 100) + '%'));
  viz.appendChild(ends);
  return viz;
}

/**
 * Turns a range track into a draggable bar. The window and the track rect are
 * captured on pointerdown: the window stays frozen for the whole drag so the
 * marker follows the pointer one-to-one, and pointermove/up listen on the
 * document so re-renders during the drag cannot tear down the interaction.
 */
function bindScrub(track, window, opts) {
  track.classList.add('scrubbable');
  track.addEventListener('pointerdown', function (event) {
    if (event.button !== 0) return;
    event.preventDefault();
    const rect = track.getBoundingClientRect();
    if (rect.width <= 0) return;
    const shareAt = function (clientX) {
      const fraction = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
      return window.min + fraction * (window.max - window.min);
    };
    opts.onScrub(shareAt(event.clientX), window);
    const move = function (e) { opts.onScrub(shareAt(e.clientX)); };
    const stop = function () {
      document.removeEventListener('pointermove', move);
      document.removeEventListener('pointerup', stop);
      document.removeEventListener('pointercancel', stop);
      if (opts.onScrubEnd) opts.onScrubEnd();
    };
    document.addEventListener('pointermove', move);
    document.addEventListener('pointerup', stop);
    document.addEventListener('pointercancel', stop);
  });
}

function numOr(value, fallback) {
  const n = Fmt.num(value);
  return n === null ? fallback : n;
}

function colorDot(color) {
  const dot = el('span', 'dot');
  dot.style.background = color || 'var(--gold)';
  return dot;
}

function isCny(currency) {
  const upper = String(currency || '').toUpperCase();
  return upper === 'CNY' || upper === 'CNH';
}

function isSatellite(category) {
  return !!category && category.specialRule === 'satellite';
}

/**
 * Shared bar scale: the largest total-based share or target across the
 * non-satellite categories, floored at 10%, +15% headroom. The satellite row
 * uses the scale but does not drive it.
 */
function overviewScale(categories) {
  let scale = 0.1;
  categories.forEach(function (category) {
    if (isSatellite(category)) return;
    scale = Math.max(
      scale,
      numOr(category.visualShare, 0),
      numOr(category.visualTarget, 0),
    );
  });
  return Math.min(scale * 1.15, 1);
}

function barPosition(fraction, scale) {
  const value = numOr(fraction, 0) / scale;
  return Math.max(0, Math.min(1, value)) * 100;
}

/**
 * Window for the cash bar, which has no rule band: it wraps just the target and the current share,
 * padded by 15% of the span (at least 0.5 percentage points), floored at zero.
 */
function fitWindow(share, targetShare) {
  const lo = Math.min(targetShare, share);
  const hi = Math.max(targetShare, share);
  const pad = Math.max((hi - lo) * 0.15, 0.005);
  const min = Math.max(0, lo - pad);
  const max = hi + pad;
  return {
    min: min,
    max: max,
    position: function (value) {
      const range = max - min;
      if (range <= 0) return 0;
      return Math.max(0, Math.min(1, (value - min) / range)) * 100;
    },
  };
}

/** Same window as the app's range bar: rule band plus the current share, 15% padding. */
function rangeWindow(share, minShare, maxShare) {
  const span = maxShare - Math.min(minShare, share);
  const pad = Math.max(span * 0.15, 0.005);
  const min = Math.max(0, Math.min(minShare, share) - pad);
  const max = Math.max(maxShare, share) + pad;
  return {
    min: min,
    max: max,
    position: function (value) {
      const range = max - min;
      if (range <= 0) return 0;
      return Math.max(0, Math.min(1, (value - min) / range)) * 100;
    },
  };
}

/**
 * One threshold column under the bar: name, percent, compact amount, gold
 * threshold unit price, and the distance to the current value (colored by
 * whether it keeps the category in range).
 */
function axisColumn(name, leftPercent, percentText, amount, goldPrice, diff, goodWhenPositive) {
  const column = el('div', 'axis-col');
  column.style.left = leftPercent + '%';
  column.appendChild(el('div', 'thr-name', name));
  column.appendChild(el('div', 'thr-pct', percentText));
  column.appendChild(el('div', 'thr-amt', Fmt.cnyCompact(amount)));
  if (goldPrice !== null && goldPrice !== undefined) {
    column.appendChild(el('div', 'thr-price', Fmt.cny(goldPrice) + '/克'));
  }
  column.appendChild(el('div', 'thr-diff ' + diffClass(diff, goodWhenPositive), diffText(diff)));
  return column;
}

function diffText(diff) {
  const value = Fmt.num(diff);
  if (value === null) return '--';
  if (value === 0) return '持平';
  return (value > 0 ? '+' : '') + Fmt.cnyCompact(diff);
}

function diffClass(diff, goodWhenPositive) {
  const value = Fmt.num(diff);
  if (value === null || value === 0) return '';
  if (goodWhenPositive === true) return value > 0 ? 'good' : 'bad';
  if (goodWhenPositive === false) return value < 0 ? 'good' : 'bad';
  return 'neutral';
}

/**
 * USD subtotal of a category's quoted holdings, mirroring the app's
 * "美元资产" line. Returns null when the category holds no USD instruments.
 */
function usdSubtotal(positions) {
  const usd = positions.filter(function (position) {
    return position.kind === 'quoted' &&
      String(position.currency || '').toUpperCase() === 'USD' &&
      position.price !== null;
  });
  if (usd.length === 0) return null;
  const total = Fmt.sum(usd.map(function (position) {
    return Fmt.mul(position.quantity, position.price) || '0';
  }));
  return /^-?0(\.0*)?$/.test(total) ? null : total;
}

