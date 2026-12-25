// Готові правила BrainRing: місця, найближче число, картки з магазином.
// Лише обчислення: бали нараховуй сам через BR.right, BR.wrong або BR.score.
const Pravyla = {
  // Місця за балами; однаковий рахунок ділить місце. [{ team, place, score }]
  places(teams) {
    const list = [...teams].sort((a, b) => b.score - a.score);
    return list.map(t => ({ team: t.id, score: t.score, place: list.findIndex(x => x.score === t.score) + 1 }));
  },
  // Хто ближче до target. values: { id команди: число }. awards: бали за місця.
  // tie 'all': рівні отримують однаково, 'none': рівні не отримують нічого. Після двох перших іде третє місце.
  closest(target, values, awards = [300, 200, 100], tie = 'all') {
    const list = Object.entries(values).filter(([, v]) => Number.isFinite(v)).map(([id, v]) => ({ team: Number(id), value: v, off: Math.abs(v - target) })).sort((a, b) => a.off - b.off);
    return list.map(x => { const place = list.findIndex(y => y.off === x.off) + 1, same = list.filter(y => y.off === x.off).length;
      return { ...x, place, points: same > 1 && tie === 'none' ? 0 : awards[place - 1] || 0 }; });
  },
  /* Картки. defs: [{ id, title, effect, value, cost, limit, grant, questions, target }]
     effect: 'multiplier' (бали x value), 'shield' (штраф не знімається), 'extraAttempt' (ще одна спроба), 'bonus' (value балів одразу),
             'extraTime' і 'consult' (value секунд), 'block' (суперники мовчать questions питань; target 'others' або 'chosen'), 'manual' (виконує ведучий).
     cost: ціна в магазині, 0 не продається; limit: скільки на команду; grant: скільки дати на старті.
     state: порожній об'єкт із твого S, картки самі ведуть у ньому облік, зберігай його через BR.save. */
  cards(defs, state) {
    state.own ||= {}; state.bought ||= {}; state.on ||= [];
    const def = id => defs.find(d => d.id === id), key = (t, id) => t + ':' + id;
    const active = (t, effect) => state.on.find(x => x.team === t && def(x.card).effect === effect && !x.spent);
    const has = (t, id) => state.own[key(t, id)] ?? def(id).grant ?? 0;
    return {
      defs, has,
      // '' або причина відмови. Бали за покупку зніми сам: BR.score(team, -cost).
      buy(t, id, score) {
        const d = def(id), k = key(t, id);
        if (!d.cost) return 'Цю картку не продають'; if (score < d.cost) return 'Не вистачає балів';
        if (d.limit && (state.bought[k] || 0) >= d.limit) return 'Більше купити не можна';
        state.own[k] = has(t, id) + 1; state.bought[k] = (state.bought[k] || 0) + 1; return '';
      },
      use(t, id, target = 0) {
        const d = def(id); if (has(t, id) < 1) return 'У команди немає цієї картки';
        if (d.effect === 'block' && d.target === 'chosen' && (!target || target === t)) return 'Оберіть суперника';
        state.own[key(t, id)] = has(t, id) - 1; state.on.push({ team: t, card: id, target, left: d.questions || 1 }); return '';
      },
      // Скільки нарахувати з урахуванням карток. points додатні за правильну, від'ємні за штраф.
      award(t, points) {
        const x = active(t, points > 0 ? 'multiplier' : 'shield'); if (!x || !points) return points;
        x.spent = true; return points > 0 ? points * def(x.card).value : 0;
      },
      again(t) { const x = active(t, 'extraAttempt'); if (x) x.spent = true; return !!x; }, // помилились, але можуть ще раз
      blocked: t => state.on.some(x => { const d = def(x.card); return d.effect === 'block' && (d.target === 'chosen' ? x.target === t : x.team !== t); }),
      next() { state.on = state.on.filter(x => --x.left > 0); },                                // питання зіграно
      active: t => state.on.filter(x => x.team === t && !x.spent).map(x => def(x.card).title)   // для підписів
    };
  }
};
