/* Pure math for the rebalance simulation tab. No DOM access, so the browser
 * and a Node test can share it. Mirrors SnapshotCalculator on the app side:
 * every category's min/target/max amount is the dynamic amount
 * p * (base - value) / (1 - p), where the base is the strategy base for the
 * dividend category and the non-dividend base for every other category. */
var SimModel = (function () {
  function num(value) {
    const n = Number(value);
    return Number.isFinite(n) ? n : 0;
  }

  function ratio(numerator, denominator) {
    return denominator > 0 ? numerator / denominator : 0;
  }

  function percentFraction(percent) {
    return num(percent) / 100;
  }

  /* Half away from zero, matching BigDecimal HALF_UP on the app side. */
  function round2(value) {
    if (value === null || value === undefined || !Number.isFinite(value)) return null;
    const sign = value < 0 ? -1 : 1;
    return sign * Math.round(Math.abs(value) * 100) / 100;
  }

  function dynAmount(p, base, value) {
    const oneMinusP = 1 - p;
    if (oneMinusP <= 0) return null;
    return round2(p * (base - value) / oneMinusP);
  }

  function build(categories, values) {
    const list = categories.map(function (category) {
      return {
        id: category.id,
        name: category.name,
        color: category.color,
        specialRule: category.specialRule || null,
        isCash: category.isCash === true,
        targetPct: num(category.targetPct),
        minPct: num(category.minPct),
        maxPct: num(category.maxPct),
        value: num(values[category.id]),
      };
    });

    let total = 0;
    let satellite = 0;
    let dividend = 0;
    list.forEach(function (category) {
      total += category.value;
      if (category.specialRule === 'satellite') satellite += category.value;
      if (category.specialRule === 'dividend') dividend += category.value;
    });
    const strategy = total - satellite;
    const portfolio = strategy - dividend;

    const rows = list.map(function (category) {
      const satelliteCategory = category.specialRule === 'satellite';
      const dividendCategory = category.specialRule === 'dividend';

      if (satelliteCategory) {
        return {
          id: category.id,
          name: category.name,
          color: category.color,
          specialRule: category.specialRule,
          valueCny: category.value,
          /** Share denominator; dragging a bar needs it to invert share -> value. */
          base: total,
          share: ratio(category.value, total),
          targetPct: 0,
          minPct: 0,
          maxPct: 0,
          targetValueCny: null,
          minValueCny: null,
          maxValueCny: null,
          gapToTargetCny: null,
          gapToMinCny: null,
          gapToMaxCny: null,
          inRange: true,
          incomplete: false,
          isSatellite: true,
          visualShare: ratio(category.value, total),
          visualTarget: 0,
          visualMin: 0,
          visualMax: 0,
        };
      }

      if (category.isCash) {
        // The cash target is the residual of the other non-dividend,
        // non-satellite categories; cash has no min/max of its own.
        let derivedPct = 100;
        list.forEach(function (other) {
          if (other.id === category.id) return;
          if (other.specialRule === 'dividend' || other.specialRule === 'satellite') return;
          derivedPct -= other.targetPct;
        });
        const cashPct = derivedPct;
        const cashP = percentFraction(cashPct);
        const cashTarget = dynAmount(cashP, portfolio, category.value);
        return {
          id: category.id,
          name: category.name,
          color: category.color,
          specialRule: category.specialRule,
          valueCny: category.value,
          base: portfolio,
          share: ratio(category.value, portfolio),
          targetPct: cashPct,
          minPct: null,
          maxPct: null,
          targetValueCny: cashTarget,
          minValueCny: null,
          maxValueCny: null,
          gapToTargetCny: cashTarget === null ? null : round2(category.value - cashTarget),
          gapToMinCny: null,
          gapToMaxCny: null,
          inRange: true,
          incomplete: false,
          isSatellite: false,
          isCash: true,
          visualShare: ratio(category.value, total),
          visualTarget: ratio(cashP * portfolio, total),
          visualMin: 0,
          visualMax: 0,
        };
      }

      // The dividend is measured against total assets (satellite included);
      // the other categories keep the non-dividend base that excludes it.
      const base = dividendCategory ? total : portfolio;
      const share = ratio(category.value, base);
      const p = percentFraction(category.targetPct);
      const minShare = percentFraction(category.minPct);
      const maxShare = percentFraction(category.maxPct);
      const targetValue = dynAmount(p, base, category.value);
      const minValue = dynAmount(minShare, base, category.value);
      const maxValue = dynAmount(maxShare, base, category.value);

      return {
        id: category.id,
        name: category.name,
        color: category.color,
        specialRule: category.specialRule,
        valueCny: category.value,
        /** Share denominator; dragging a bar needs it to invert share -> value. */
        base: base,
        share: share,
        targetPct: category.targetPct,
        minPct: category.minPct,
        maxPct: category.maxPct,
        targetValueCny: targetValue,
        minValueCny: minValue,
        maxValueCny: maxValue,
        gapToTargetCny: targetValue === null ? null : round2(category.value - targetValue),
        gapToMinCny: minValue === null ? null : round2(category.value - minValue),
        gapToMaxCny: maxValue === null ? null : round2(category.value - maxValue),
        inRange: share >= minShare && share <= maxShare,
        incomplete: false,
        isSatellite: false,
        isCash: false,
        // The simulation chart is a total-asset composition that includes
        // satellite, so every bar uses total assets as its denominator.
        visualShare: ratio(category.value, total),
        visualTarget: ratio(p * base, total),
        visualMin: ratio(minShare * base, total),
        visualMax: ratio(maxShare * base, total),
      };
    });

    return {
      totalValueCny: total,
      strategyValueCny: strategy,
      portfolioValueCny: portfolio,
      dividendValueCny: dividend,
      satelliteValueCny: satellite,
      categories: rows,
    };
  }

  return { build: build, dynAmount: dynAmount, ratio: ratio, round2: round2 };
})();

if (typeof module !== 'undefined' && module.exports) module.exports = SimModel;
