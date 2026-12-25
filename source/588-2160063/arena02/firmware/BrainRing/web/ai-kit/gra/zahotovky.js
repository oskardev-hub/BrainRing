// Готові заготовки: світи (тло, кольори, картки, рух), ефекти й вигляд карток. Перелік і рецепти: SKILL.md.
// Брати не обов'язково. Свій ефект чи світ допиши у vmist.js: Zahotovky.fx.pitsa = '🍕|20|60|8|0|3|60'; Zahotovky.worlds.miy = '...'.
const Zahotovky = (() => {
  // Світ: небо зверху вниз | найближча земля | головний колір | шари тла | ефект | картки | шрифт | музика
  const worlds = {
    kosmos: '04061a 1a1250 5a2a86|0a0722|ffd166|stars nebula planet peaks|zirky|sklo|tech|tayna',
    raketa: '020817 0b2a5c 2f7fb8|06121f|7de3ff|stars nebula moon e🚀🛰 dunes|zorepad|ekran|tech|bij',
    mars: '2a0d12 8a2f1c e88a4a|3a120c|ffd08a|stars sun dunes e🛸|pyl|metal|tech|tayna',
    matrytsia: '010a05 03240f 0a5a2a|010a05|5dff9b|circuit grid|matrytsia|ekran|mono|bij',
    kiber: '0a0420 3a0a5a d0227a|07031a|3df0ff|stars city grid|iskry|neon|tech|bij',
    retro: '120428 5a1378 ff5e7a|0d0220|ffe14d|stars sun grid palms|zirky|neon|tech|svyato',
    disko: '14041f 4a0f6b a0258a|0b0212|ffd23f|beams bokeh stage|zaichyky|neon|thick|svyato',
    kontsert: '08060f 2b1150 8a2be0|050308|ff5fa2|beams bokeh stage crowd|noty|sklo|thick|bij',
    studiya: '060b2a 132a7a 2f6bff|050822|ffd23f|rays beams stage|zaichyky|ekran|thick|svyato',
    teatr: '1c0408 5a0f1c a3283a|120205|f1c56b|rays curtain stage|pyl|zoloto|serif|tayna',
    tsyrk: '2a0610 8a1428 d8433a|1a0408|ffd23f|tent flags stage|konfeti|zoloto|thick|svyato',
    kino: '0a0a10 241a2e 5a3a3a|060508|f5c24b|beams curtain crowd|pyl|papir|serif|tayna',
    kazyno: '04140c 0a3a22 14603a|020a06|f5c451|rays bokeh e♠♥♦♣|karty|zoloto|serif|tayna',
    zoloto: '120b02 3a2606 8a5e14|0a0601|ffd86b|rays bokeh stage|monety|zoloto|serif|svyato',
    ohon: '1a0402 6a1404 f0641a|140301|ffb84a|rays bokeh peaks|iskry|kamin|thick|bij',
    vulkan: '14060a 4a0f10 d8401c|0c0304|ff9c3f|stars volcano peaks|popil|kamin|thick|bij',
    pustelia: '3a1a4a c0584a ffc07a|5a2a1c|ffe6a0|sun dunes e🐪🌵|pyl|papir|serif|tayna',
    yehypet: '2a1030 a04a3a f5b860|4a2410|ffd76b|sun pyramids dunes|pyl|kamin|serif|tayna',
    zakhid: '3a1420 b8482c ffb45a|2a0e0a|ffd98a|sun mesas dunes e🌵|pyl|derevo|serif|bij',
    zamok: '0c1030 2a3a78 8a78b8|070a1e|ffd98a|stars moon hills castle|svitliachky|kamin|serif|tayna',
    kazka: '1c1048 6a3a9a f09ac0|140a34|ffe08a|stars moon clouds castle hills|zirky|sklo|round|svyato',
    lytsari: '141a2a 3a4a6a 9a8a80|0c1018|ffcf70|clouds peaks castle flags|pyl|kamin|serif|bij',
    drakon: '16060c 5a1220 c8542a|0c0306|ffb347|clouds volcano castle|iskry|kamin|serif|bij',
    chary: '0c0828 32186a 6a3ab8|080418|b8f0ff|stars arches shelves|svitliachky|papir|serif|tayna',
    biblioteka: '1a0e08 4a2c16 8a5a2c|100804|ffd592|arches shelves beams|storinky|papir|serif|tayna',
    detektyv: '0a0c12 262c38 5a5a52|06070a|ffc94f|moon city fog|doshch|papir|mono|tayna',
    misto: '0a1030 2a3a7a e08a6a|060a1c|ffd76b|stars moon city|zaichyky|sklo|tech|svyato',
    dakh: '1a1040 8a3a7a ffa06a|100a24|fff08a|sun clouds city|litaky|sklo|round|svyato',
    zhakh: '060a10 1a2430 4a5a4a|030506|ff7a2a|moon fog graves pines|kazhany|kamin|serif|tayna',
    helovin: '12061c 4a1a4a d8641c|0a0310|ff9a2a|moon pines graves e🎃|kazhany|derevo|round|tayna',
    lis: '06221c 1c5a3a 9ac86a|04140e|e8ff8a|rays hills pines trees|svitliachky|derevo|round|tayna',
    dzhunhli: '03201a 0f5a34 7ab83a|02120c|ffe14d|rays hills palms trees|motyli|derevo|round|bij',
    dyno: '1a2a1a 4a7a3a e8b85a|0c1a0e|ffe07a|sun volcano hills palms e🦕🦖|popil|kamin|thick|bij',
    ferma: '2a7ac0 8ac8e8 ffe8a8|2a5a1c|ffe14d|sun clouds hills trees e🐄🐓|kulbaba|derevo|round|svyato',
    pikhnyk: '1a6a8a 5ab8b0 ffe08a|1c5a2c|fff08a|sun clouds hills trees|motyli|papir|round|svyato',
    more: '032a5a 0a6aa0 6ad8e0|021a3a|ffe28a|sun clouds waves|chaiky|sklo|round|svyato',
    pliazh: '1a5aa0 5ac0d8 ffdca0|c89a5a|fff08a|sun clouds waves palms|kulky|papir|round|svyato',
    pidvoda: '021a3a 05508a 1aa0b8|011022|9affea|rays coral bubbles e🐠🐙|bulbashky|sklo|round|tayna',
    piraty: '0a1a30 1a4a6a c8784a|060e1a|ffce6b|moon clouds waves e⛵🏝|chaiky|derevo|serif|bij',
    ostriv: '2a1a5a c8507a ffc07a|140c30|ffe98a|sun waves palms|iskry|derevo|round|svyato',
    zyma: '0a1e44 2a5a9a a8d8f0|0c2448|bfefff|stars moon peaks pines snow|snih|lid|round|svyato',
    noviy: '06142e 123a6a 3a7ab0|041022|ffd76b|stars aurora pines snow e🎄🎁|snizhynky|lid|round|svyato',
    pivnich: '020c1e 06304a 1a8a7a|031020|9affd8|stars aurora peaks snow|snih|lid|tech|tayna',
    vesna: '2a4a8a 8a9ad8 ffc8dc|1c4a34|ffe0f0|sun clouds hills blossom|peliustky|sklo|round|svyato',
    lito: '1a5ab0 5ab8f0 ffe9a0|1c6a2c|fff07a|sun clouds hills trees|kulbaba|papir|round|svyato',
    osin: '2a1a30 a8482c ffb85a|2a0e08|ffd27a|sun hills maples trees|lystia|derevo|serif|tayna',
    doshch: '0c1826 2a4258 6a8a9a|060e16|a8e0ff|clouds fog city|zlyva|sklo|tech|tayna',
    ranok: '3a3a7a e89a9a ffe0b0|1a2a3a|fff3c0|sun clouds peaks hills|litaky|sklo|round|svyato',
    stadion: '041a30 0c4a6a 2a9a5a|02200e|f8ff6a|beams crowd pitch|konfeti|ekran|thick|bij',
    perehony: '0c0c14 2a2a3a d83a2a|07070c|ffe14d|beams city road|iskry|metal|tech|bij',
    boks: '100408 4a0a14 b81a2a|080204|ffd23f|beams crowd stage|zaichyky|metal|thick|bij',
    komiks: '0a4ad8 1a8af0 6ad0ff|06206a|ffe600|burst dots|zirky|komiks|round|svyato',
    ihry: '0c0838 2a1a9a 6a4af0|060420|5dffb0|grid pixels|pikseli|ekran|mono|bij',
    shkola: '0c2a22 1a4a3a 2a6a52|06180f|fff3a0|chalk|formuly|doshka|hand|svyato',
    laboratoria: '04202a 0a4a5a 2a9aa0|02141a|b8ff5a|hex bokeh e🧪⚗|bulbashky|sklo|tech|tayna',
    kukhnia: '3a1408 a84a1c ffc06a|2a0e06|fff0b0|tiles bokeh e🍅🧀|yizha|papir|round|svyato',
    solodko: '8a2a6a e86aa8 ffd0e0|5a1a4a|fff0a0|clouds hills dots e🍭🍩|tsukerky|papir|round|svyato',
    vesillia: '4a2440 b86a8a ffe0d8|2a1226|fff0d0|bokeh blossom arches|peliustky|zoloto|serif|svyato',
    kokhannia: '3a0a24 a82a5a ff9ab0|20061a|ffe0ea|bokeh clouds|sertsia|sklo|round|tayna',
    denj: '2a1a7a 8a3ad0 ff8ac0|180e4a|ffe14d|bokeh flags burst|kulky|sklo|round|svyato',
    ukraina: '0a3a8a 2a7ad8 9ad0ff|b8860b|ffd700|sun clouds hills sunflowers|kolosky|derevo|round|svyato',
    vyshyvanka: '3a0810 7a1420 b8283a|1c0408|fff0d8|stitch|peliustky|papir|serif|svyato',
    vechirka: '10062e 3a1a8a e03a9a|080318|5dffe0|beams bokeh flags|konfeti|neon|round|svyato',
    skarb: '0c0a1a 2a2440 6a4a2a|06050e|ffd24a|cave bokeh e💎🗝|monety|kamin|serif|tayna',
    pidzemelia: '08080e 1e1c2e 4a3a4a|040408|ffb04a|bricks arches|iskry|kamin|serif|tayna',
    robot: '0a141a 1a3440 4a7a80|050c10|ff9a3a|hex circuit|hvyntyky|metal|tech|bij',
    ferzi: '101014 2c2a34 6a5a4a|08080a|ffe6b0|checker beams|pyl|derevo|serif|tayna'
  };
  // Ефект: що летить (емодзі або @форма:кольори) | скільки | розмір | падіння | вбік | гойдання | обертання | t мерехтить, g світиться
  const fx = {
    snih: '@dot:ffffff,d8f0ff|70|16|9|2|3|0', snizhynky: '@flake:ffffff,bfe8ff|42|40|7|1|4|40', zametil: '@dot:ffffff|110|14|16|34|3|0', krystaly: '@gem:bfefff,ffffff|24|34|7|0|3|50|t',
    lystia: '@leaf:e8742c,f2b033,c23a22,8a5a1c|34|54|9|3|9|110', klen: '🍁🍂|24|48|9|3|8|100', zholudi: '🌰🍂🍄|22|42|12|0|3|120', peliustky: '@petal:ffc4dc,ff9ac0,fff0f6|40|32|7|5|8|120', kvity: '🌸🌼🌺|24|42|6|2|6|60', troiandy: '@petal:d81e3a,ff5a6a|38|36|8|2|7|110',
    kulbaba: '@puff:ffffff|26|34|-3|7|6|20', kolosky: '🌾🌻|20|46|7|2|5|50', motyli: '🦋|12|46|-2|7|14|10', bdzholy: '🐝|12|36|-1|11|12|6', svitliachky: '@glow:e8ff8a,ffe98a|34|26|-2|2|10|0|tg', zaichyky: '@glow:ffffff,ffd98a,9ad8ff|22|90|-2|1|8|0|tg',
    doshch: '@rain:bfe4ff|90|44|95|-9|0|0', zlyva: '@rain:d8f0ff|170|56|130|-22|0|0', veselka: '🌈☁|9|120|0|5|2|0', khmary: '☁|9|130|0|4|1|0', blyskavky: '⚡|12|54|18|0|2|10|t', vitrylo: '⛵🌊|9|64|0|7|3|6',
    zirky: '@star:ffffff,ffe9a0|46|20|0|0|0|10|tg', zorepad: '@comet:ffffff,9ad8ff|12|120|44|-60|0|0|g', planety: '🪐🌍🌕|8|84|1|4|3|8', rakety: '🚀🛸👽|10|64|-14|5|5|8', litaky: '✈🎈|9|58|-3|9|3|4', meteory: '@comet:ffb45a,ff6a2a|14|130|60|-70|0|0|g',
    iskry: '@glow:ffb84a,ff7a2a,ffe9a0|60|13|-16|3|7|0|tg', popil: '@dot:8a7a78,5a4c4a,ff9a4a|60|10|6|3|5|0', vohon: '@glow:ff5a1a,ffb02a|44|80|-26|0|6|0|tg', dym: '@puff:8a8a9a|16|170|-5|3|6|8', pyl: '@glow:ffe9c0|42|10|-1|2|6|0|tg', tuman: '@puff:c8d8e8|12|330|0|5|3|2',
    konfeti: '@strip:ffd23f,ff5a7a,4fc3f7,7ed957,ffffff|60|22|14|1|6|300', serpantyn: '@curl:ffd23f,ff5a7a,4fc3f7,b98aff|26|60|11|1|7|90', blyskitky: '@gem:ffe9a0,ffffff,ffc0e8|50|16|8|0|3|200|tg', kulky: '🎈|16|70|-9|1|6|6', podarunky: '🎁🎀|18|50|10|0|3|40', salut: '🎆🎇|8|120|0|0|0|0|t', likhtaryky: '🏮|14|58|-5|1|5|4|g', medali: '🏅🏆🥇|16|50|10|0|3|30',
    monety: '🪙💰|26|42|15|0|1|160', hroshi: '💵💸|24|50|11|2|9|70', diamanty: '💎|22|40|12|0|2|60', karty: '♠♥♦♣🃏|24|48|10|1|5|90', kubyky: '🎲|18|46|14|0|2|180', korony: '👑|14|50|8|0|3|20',
    noty: '🎵🎶|22|44|-9|2|8|14', plativky: '💿🎧🎸|16|50|9|0|3|80', kinozal: '🍿🎬🎞|18|50|10|0|3|60', litery: '=АБВГҐДЕЄЖЗІЇКЛМНОПРСТУФХЦЧШЩЮЯ|34|40|8|0|3|30', tsyfry: '=0123456789|40|38|10|0|2|30', formuly: '=∑π√∞÷×+=²%|26|46|-3|2|5|12', matrytsia: '=01ﾊﾐﾋｰｳｼﾅ|120|24|40|0|0|0|t', pytannia: '=???!|24|56|8|0|4|30', storinky: '📖📜📄|16|48|7|3|9|40',
    pikseli: '@pix:5dffb0,ff5fa2,ffe14d,6ad0ff|40|24|12|0|0|0', heimpady: '🎮👾🕹|18|46|10|0|3|40', hvyntyky: '⚙🔩|20|44|9|0|2|120', robotyky: '🤖🔋|12|50|8|0|3|20', virusy: '🦠🧬|16|46|-3|3|7|30',
    bulbashky: '@ring:bff4ff|40|40|-13|1|6|0', ryby: '🐟🐠🐡|14|50|0|10|5|4', meduzy: '🪼🐙|10|64|-4|1|8|6', chaiky: '🕊|8|48|0|10|6|4', kachechky: '🦆|12|52|0|7|4|8', kazhany: '🦇|16|46|-2|13|14|10', pryvydy: '👻|12|58|-5|3|10|6', pavuky: '🕷🕸|14|46|6|0|2|10', harbuzy: '🎃|16|50|9|0|3|40',
    sertsia: '@heart:ff5a7a,ff9ab0,ffffff|30|36|-9|1|7|16', pirja: '@feather:ffffff,ffe9d0|22|56|6|3|13|50', lapky: '🐾|22|40|6|0|1|10', kotyky: '🐱🐶🐾|16|50|8|0|3|30', zvirky: '🦁🐯🐻🐼|16|52|8|0|3|30', dynozavry: '🦕🦖🥚|14|56|8|0|3|20', yedynorohy: '🦄🌈⭐|16|52|-5|2|7|10',
    yizha: '🍕🍔🍟🌭|20|48|10|0|3|70', frukty: '🍓🍋🍇🍉|22|46|10|0|3|70', tsukerky: '🍬🍭🍩🧁|22|46|9|0|4|60', popkorn: '🍿|24|40|12|0|2|140', kava: '☕🍪|16|46|7|0|3|20', miachi: '⚽🏀🏐🎾|18|50|18|0|1|200', praportsi: '🏁🚩|16|48|8|2|5|20', mashyny: '🏎🚗🏍|10|58|0|26|1|0', smaily: '😂🤣😎🤩|20|50|9|0|4|40', memy: '😂💀🗿🐸|18|52|10|0|4|60', ochi: '👀|14|50|5|0|3|0|t', emotsii: '😱🤯🥳|18|50|9|0|4|30', strilky: '➡|14|46|0|24|0|0', kliuchi: '🗝🔒|16|46|8|0|3|50', lupy: '🔍❓|16|48|6|0|5|20', prapory: '🇺🇦💛💙|20|44|8|1|5|20', yalynky: '🎄⛄🎅|14|52|8|0|3|20', ihrashky: '🧸🪀🧩|18|48|10|0|3|60'
  };
  const FONTS = { tech: 'Bahnschrift,"Arial Narrow","Roboto Condensed",sans-serif', serif: 'Georgia,"Times New Roman",serif', round: '"Arial Rounded MT Bold","Trebuchet MS",Nunito,sans-serif', thick: 'Impact,"Arial Black","Roboto Condensed",sans-serif', mono: 'Consolas,"Roboto Mono",monospace', hand: '"Segoe Print","Comic Sans MS","Marker Felt",cursive' };
  const ROUND = { sklo: 2.6, papir: .5, neon: 1.2, ekran: .6, zoloto: 1, kamin: .8, derevo: 1.4, metal: .4, lid: 2, komiks: 1, doshka: .4 };
  const MOVES = 'zoom slide flip drop swing blur rise';

  const W = 1920, H = 1080, TAU = Math.PI * 2, root = document.documentElement, calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const rgb = h => [0, 2, 4].map(i => parseInt(h.slice(i, i + 2), 16)), lum = h => { const [r, g, b] = rgb(h); return r * .3 + g * .59 + b * .11; };
  const mix = (a, b, k) => { const x = rgb(a), y = rgb(b); return x.map((v, i) => Math.round(v + (y[i] - v) * k).toString(16).padStart(2, '0')).join(''); };
  const seeded = s => { let n = [...s].reduce((a, c) => a * 31 + c.charCodeAt(0) | 0, 7); return (a = 1, b = 0) => { n = Math.imul(n ^ n >>> 15, 0x2c1b3c6d) + 0x6d2b79f5 | 0; return b + ((n ^ n >>> 13) >>> 0) / 4294967296 * (a - b); }; };
  const canvas = (w, h) => { const c = document.createElement('canvas'); c.width = w; c.height = h; return c; };

  // ---- Тло: шари від далеких до близьких.
  function paint(name) {
    const [sky, ground, main, layers] = worlds[name].split('|'), s = sky.split(' '), el = canvas(W, H), c = el.getContext('2d'), r = seeded(name);
    const many = (n, f) => { for (let i = 0; i < n; i++) f(i); }, fill = v => { c.fillStyle = v[0] === '#' || typeof v !== 'string' ? v : '#' + v; };
    const box = (x, y, w, h, v) => { if (v) fill(v); c.fillRect(x, y, w, h); }, oval = (x, y, a, b, v, t = 0) => { if (v) fill(v); c.beginPath(); c.ellipse(x, y, a, b, t, 0, TAU); c.fill(); };
    const poly = (p, v) => { fill(v); c.beginPath(); p.forEach(([x, y], i) => i ? c.lineTo(x, y) : c.moveTo(x, y)); c.fill(); };
    const glow = (x, y, a, v, k = 'cc') => { const g = c.createRadialGradient(x, y, 0, x, y, a); g.addColorStop(0, '#' + v + k); g.addColorStop(1, '#' + v + '00'); c.fillStyle = g; c.fillRect(x - a, y - a, a * 2, a * 2); };
    const lit = f => { c.save(); c.globalCompositeOperation = 'lighter'; f(); c.restore(); };
    const down = (y, h, ...v) => { const g = c.createLinearGradient(0, y, 0, y + h); v.forEach((x, i) => g.addColorStop(i / (v.length - 1), '#' + x)); return g; };
    let depth = 0; const total = layers.split(' ').length, far = () => mix(s[2], ground, Math.min(1, .35 + depth / total * .65));
    // Лінія рельєфу: сума хвиль, рівна посередині екрана не буває.
    const ridge = (y, up, k, sharp) => { const a = r(9), b = r(9), p = [[0, H]]; for (let x = 0; x <= W + 16; x += 16) { const w = Math.sin(x / W * k * 3 + a) * .6 + Math.sin(x / W * k * 7 + b) * .3; p.push([x, y - up * (sharp ? 1 - 2 * Math.abs((x / W * k + a) % 1 - .5) + w * .35 : w)]); } p.push([W, H]); return p; };
    const at = (p, x) => (p.find(q => q[0] >= x) || p[1])[1];
    const pine = (x, y, h, v) => many(4, i => poly([[x, y - h + i * h * .16], [x - h * (.12 + i * .06), y - h * (.62 - i * .2)], [x + h * (.12 + i * .06), y - h * (.62 - i * .2)]], v));
    const round = (x, y, h, tones) => { box(x - h * .04, y - h * .5, h * .08, h * .5, mix(ground, '000000', .4)); many(9, i => oval(x + r(h * .32, -h * .32), y - h * r(.95, .5), h * .2, h * .18, tones[i % tones.length])); };
    const L = {
      stars() { many(260, () => { c.globalAlpha = r(1, .25); oval(r(W), r(H * .7), r(2.6, .7), r(2.6, .7), 'ffffff'); }); c.globalAlpha = 1; },
      nebula() { lit(() => many(16, i => glow(r(W), r(H * .75), r(520, 180), i % 3 ? s[2] : main, i % 3 ? '40' : '22'))); },
      planet() { const x = 1480, y = 300, a = 170; glow(x, y, 420, main, '44'); c.save(); c.beginPath(); c.arc(x, y, a, 0, TAU); c.clip(); box(x - a, y - a, a * 2, a * 2, down(y - a, a * 2, main, s[2], s[1])); many(6, i => oval(x + r(40), y - a + 40 + i * 58, a * 1.2, r(18, 6), mix(main, s[1], r(.8, .3)), -.2)); glow(x + 150, y + 90, 300, '000000', 'cc'); c.restore();
        c.strokeStyle = '#' + mix(main, 'ffffff', .4) + 'cc'; c.lineWidth = 16; c.beginPath(); c.ellipse(x, y, a * 1.8, a * .42, -.25, .1, Math.PI - .1); c.stroke(); oval(260, 210, 44, 44, mix(s[2], 'ffffff', .3)); glow(276, 226, 60, '000000', '88'); },
      moon() { const x = 1500, y = 230; glow(x, y, 420, 'fff6d8', '66'); oval(x, y, 104, 104, 'fff6dc'); many(7, () => oval(x + r(66, -66), y + r(66, -66), r(20, 7), r(18, 6), 'e6d9b4')); },
      sun() { const x = 1420, y = 560; lit(() => { glow(x, y, 780, s[2], '99'); glow(x, y, 360, main, 'bb'); }); oval(x, y, 120, 120, mix(main, 'ffffff', .55)); },
      aurora() { lit(() => { for (let b = 0; b < 3; b++) for (let x = 0; x < W; x += 7) { const y = 210 + b * 90 + Math.sin(x / 260 + b * 2) * 90, h = 260 + Math.sin(x / 47 + b) * 80; const g = c.createLinearGradient(0, y - h, 0, y + 40); g.addColorStop(0, '#' + main + '00'); g.addColorStop(.8, '#' + (b % 2 ? main : '4affc0') + '30'); g.addColorStop(1, '#4affc000'); c.fillStyle = g; c.fillRect(x, y - h, 9, h + 40); } }); },
      clouds() { many(7, i => { const x = r(W), y = r(420, 90), z = r(1.5, .7), v = mix(s[2], 'ffffff', .45); c.globalAlpha = .5; many(9, () => glow(x + r(190, -190) * z, y + r(36, -36) * z, 120 * z, v, '88')); }); c.globalAlpha = 1; },
      fog() { many(12, () => { c.save(); c.scale(3, 1); glow(r(W / 3), r(H, H * .5), r(230, 120), s[2], '44'); c.restore(); }); },
      rays() { lit(() => many(15, i => { const a = i / 14 * 2.6 + .27, g = c.createRadialGradient(W / 2, -160, 60, W / 2, -160, 1500); g.addColorStop(0, '#' + main + '3a'); g.addColorStop(1, '#' + main + '00'); c.fillStyle = g; c.beginPath(); c.moveTo(W / 2, -160); c.lineTo(W / 2 + Math.cos(a) * 2200, Math.sin(a) * 2200); c.lineTo(W / 2 + Math.cos(a + .09) * 2200, Math.sin(a + .09) * 2200); c.fill(); })); },
      beams() { lit(() => [130, 480, 1440, 1790].forEach((x, i) => { const to = W / 2 + (x - W / 2) * (i % 3 ? .2 : 1.1) + (i < 2 ? 260 : -260), g = c.createLinearGradient(x, 0, to, H); g.addColorStop(0, '#' + (i % 2 ? main : mix(s[2], 'ffffff', .3)) + '99'); g.addColorStop(1, '#' + s[2] + '00'); c.fillStyle = g; c.beginPath(); c.moveTo(x - 14, 0); c.lineTo(x + 14, 0); c.lineTo(to + 230, H); c.lineTo(to - 230, H); c.fill(); glow(x, 8, 90, 'ffffff', 'ee'); })); },
      bokeh() { lit(() => many(38, i => { const x = r(W), y = r(H), a = r(80, 18); c.globalAlpha = r(.3, .07); oval(x, y, a, a, i % 2 ? main : mix(s[2], 'ffffff', .3)); })); },
      stage() { box(0, 860, W, 220, down(860, 220, mix(s[1], ground, .4), ground)); lit(() => { c.save(); c.scale(1, .22); glow(W / 2, 4300, 900, main, '66'); c.restore(); }); many(24, i => glow(i * 84, 862, 34, main, 'dd')); },
      hills() { many(3, i => { const p = ridge(690 + i * 110, 70, 1 + i * .6); fill(down(600 + i * 110, 420, mix(s[2], ground, .3 + i * .28), mix(s[2], ground, .55 + i * .22))); c.beginPath(); p.forEach(q => c.lineTo(...q)); c.fill(); }); },
      peaks() { many(3, i => { const p = ridge(800 + i * 80, 330 - i * 90, 2.4 + i * 1.3, 1), v = mix(s[2], ground, .4 + i * .3); poly(p, v); if (!i) p.forEach(([x, y], j) => { if (j > 1 && j < p.length - 2 && y < p[j - 1][1] && y <= p[j + 1][1]) poly([[x, y], [x - 40, y + 70], [x - 12, y + 56], [x + 6, y + 84], [x + 26, y + 54], [x + 44, y + 72]], mix(v, 'ffffff', .65)); }); }); },
      volcano() { lit(() => glow(1440, 430, 420, 'ff6a1a', 'bb')); poly([[1000, H], [1370, 440], [1400, 455], [1480, 455], [1510, 440], [1900, H]], mix(s[1], ground, .6)); [[1400, 90], [1440, 0], [1470, 60]].forEach(([x, d]) => { c.strokeStyle = '#ff8a2a'; c.lineWidth = 12; c.beginPath(); c.moveTo(x, 452); c.bezierCurveTo(x - 20, 600, x + d, 700, x + d - 40, 900); c.stroke(); }); many(9, i => glow(1440 + i * 16, 380 - i * 38, 80 + i * 14, i % 2 ? '3a2a2a' : ground, 'aa')); },
      city() { many(2, k => { let x = -20; const v = mix(s[1], ground, k ? .9 : .45); while (x < W) { const w = r(150, 70), h = r(k ? 430 : 640, 170), y = H - h; box(x, y, w, h, v); if (r() > .7) box(x + w / 2 - 3, y - 70, 6, 70, v); for (let a = x + 14; a < x + w - 16; a += 24) for (let b = y + 20; b < H - 20; b += 34) if (r() > .55) { c.globalAlpha = r(.95, .35); box(a, b, 11, 17, r() > .2 ? main : mix(main, 'ffffff', .6)); } c.globalAlpha = 1; x += w + r(16); } }); },
      castle() { const v = mix(s[1], ground, .75), tower = (x, w, h, roof) => { const y = 930 - h; box(x, y, w, h + 200, v); poly([[x - 14, y], [x + w / 2, y - roof], [x + w + 14, y]], mix(v, main, .22)); box(x + w / 2 - 2, y - roof - 46, 4, 50, v); poly([[x + w / 2, y - roof - 46], [x + w / 2 + 40, y - roof - 32], [x + w / 2, y - roof - 18]], main); many(3, i => { box(x + w / 2 - 8, y + 34 + i * 82, 16, 32, main); oval(x + w / 2, y + 34 + i * 82, 8, 10); }); }; [[180, 80, 300, 110], [330, 110, 470, 170], [500, 80, 340, 120], [1440, 90, 330, 130], [1590, 120, 500, 180], [1770, 80, 300, 110]].forEach(a => tower(...a)); [[180, 400], [1440, 410]].forEach(([x, w]) => { box(x, 800, w, 300, v); for (let i = x; i < x + w; i += 44) box(i, 778, 24, 26, v); }); },
      pyramids() { [[230, 420, 700], [1250, 560, 900], [900, 260, 460]].forEach(([x, h, w]) => { poly([[x, 900], [x + w / 2, 900 - h], [x + w, 900]], mix(s[2], ground, .35)); poly([[x + w / 2, 900 - h], [x + w, 900], [x + w * .62, 900]], mix(s[2], ground, .7)); }); },
      mesas() { [[60, 330, 380], [1340, 420, 460], [980, 190, 220]].forEach(([x, h, w]) => { poly([[x - 60, 930], [x + 10, 930 - h * .5], [x + 26, 930 - h], [x + w - 26, 930 - h], [x + w - 8, 930 - h * .5], [x + w + 60, 930]], mix(s[1], ground, .5)); many(5, i => box(x + 26, 930 - h + i * h * .14 + 14, w - 52, 5, mix(s[2], ground, .4))); }); },
      dunes() { many(4, i => { const p = ridge(800 + i * 70, 54, 1.1 + i * .4); fill(down(740 + i * 70, 300, mix(s[2], ground, .15 + i * .2), mix(s[2], ground, .5 + i * .16))); c.beginPath(); p.forEach(q => c.lineTo(...q)); c.fill(); }); },
      waves() { box(0, 640, W, 440, down(640, 440, mix(s[2], s[1], .35), s[1], ground)); lit(() => many(70, () => box(r(1660, 1180), r(900, 650), r(130, 20), 3, '#' + main + '66'))); many(6, i => { const y = 700 + i * 66, a = r(9); c.fillStyle = '#' + mix(s[1], ground, i / 6) + 'dd'; c.beginPath(); c.moveTo(0, H); for (let x = 0; x <= W; x += 12) c.lineTo(x, y + Math.sin(x / 90 + a) * 9 + Math.sin(x / 210 + a) * 14); c.lineTo(W, H); c.fill(); c.strokeStyle = '#ffffff3a'; c.lineWidth = 3; c.stroke(); }); },
      pines() { many(3, k => { const p = ridge(900 + k * 60, 26, 2); poly(p, mix(s[1], ground, .45 + k * .27)); for (let x = r(30); x < W; x += r(80 - k * 8, 30)) if (k < 2 || x < 560 || x > 1360) pine(x, at(p, x) + 14, r(230 + k * 120, 120 + k * 60), mix(s[1], ground, .45 + k * .27 + r(.06))); }); },
      trees() { const v = mix(ground, main, .16); box(0, 1010, W, 70, ground); [60, 230, 420, 1500, 1690, 1860].forEach(x => round(x, 1040, r(520, 300), [mix(ground, s[1], .5), v, mix(ground, s[2], .4)])); },
      maples() { [90, 330, 1560, 1830].forEach(x => round(x, 1030, r(640, 420), ['c23a22', 'e8742c', 'f2b033', 'a82a1c'])); },
      blossom() { [70, 300, 1600, 1840].forEach(x => round(x, 1040, r(640, 420), ['ffb0d0', 'ffd6e6', 'f58ab4', 'fff0f6'])); },
      sunflowers() { many(46, i => { const x = r(W), y = 900 + i * 4, a = 18 + i * .7; box(x - 3, y, 6, 200, '2a6a1c'); many(12, j => oval(x + Math.cos(j / 12 * TAU) * a, y + Math.sin(j / 12 * TAU) * a, a * .55, a * .24, 'ffcf1a', j / 12 * TAU)); oval(x, y, a * .6, a * .6, '4a2408'); }); },
      palms() { [[130, 1], [330, .72], [1610, .8], [1800, 1.05]].forEach(([x, z]) => { const v = mix(ground, '000000', .25), y = 1080 - 640 * z, lean = x < 900 ? 70 : -70; c.strokeStyle = '#' + v; c.lineWidth = 24 * z; c.beginPath(); c.moveTo(x, H); c.quadraticCurveTo(x, y + 260, x + lean, y); c.stroke(); many(9, i => { const a = i / 8 * Math.PI * 1.25 - .4 + Math.PI, l = 260 * z, ex = x + lean + Math.cos(a) * l, ey = y + Math.sin(a) * l * .55 + 70; fill(v); c.beginPath(); c.moveTo(x + lean, y); c.quadraticCurveTo(x + lean + Math.cos(a) * l * .6, y + Math.sin(a) * l - 50, ex, ey); c.quadraticCurveTo(x + lean + Math.cos(a) * l * .5, y + Math.sin(a) * l * .6 + 10, x + lean, y + 16); c.fill(); }); }); },
      snow() { many(2, i => { const p = ridge(930 + i * 60, 28, 1.4 + i); fill(down(900, 200, 'f4fbff', 'a8c8e8')); c.beginPath(); p.forEach(q => c.lineTo(...q)); c.fill(); }); },
      graves() { box(0, 980, W, 100, ground); [110, 330, 520, 1400, 1610, 1800].forEach((x, i) => { const h = 130 + i % 3 * 40, v = mix(s[2], ground, .55); c.save(); c.translate(x, 1000); c.rotate((i % 3 - 1) * .09); if (i % 2) { box(-9, -h, 18, h, v); box(-40, -h * .74, 80, 18, v); } else { box(-46, -h * .7, 92, h * .7, v); oval(0, -h * .7, 46, 46, v); } c.restore(); }); },
      curtain() { const v = s[2]; [[0, 1], [W, -1]].forEach(([x, d]) => many(9, i => { const g = c.createLinearGradient(x + d * i * 46, 0, x + d * (i * 46 + 60), 0); g.addColorStop(0, '#' + mix(v, '000000', .6)); g.addColorStop(.5, '#' + mix(v, 'ffffff', .1)); g.addColorStop(1, '#' + mix(v, '000000', .7)); c.fillStyle = g; c.fillRect(Math.min(x + d * i * 46, x + d * (i * 46 + 60)), 0, 60, H - i * 16); })); for (let x = 0; x < W; x += 160) { fill(down(0, 150, mix(v, '000000', .5), v)); c.beginPath(); c.ellipse(x + 80, 0, 96, 130, 0, 0, Math.PI); c.fill(); c.strokeStyle = '#' + main; c.lineWidth = 7; c.stroke(); } },
      tent() { many(22, i => { const a = i / 22 * W * 1.6 - W * .3; poly([[W / 2, -120], [a, 760], [a + W * 1.6 / 22, 760]], i % 2 ? 'fff0d8' : s[2]); }); box(0, 0, W, 780, down(0, 780, '00000033', '000000bb')); for (let i = 0; i < 24; i++) oval(i * 84 + 40, 760, 46, 40, i % 2 ? 'fff0d8' : s[2]); box(0, 800, W, 280, ground); },
      flags() { [[-40, 60, 1000], [920, 60, 1000]].forEach(([x, y, w]) => { c.strokeStyle = '#ffffff88'; c.lineWidth = 3; c.beginPath(); c.moveTo(x, y); c.quadraticCurveTo(x + w / 2, y + 170, x + w, y); c.stroke(); many(13, i => { const t = (i + .5) / 13, px = x + w * t, py = y + 340 * t * (1 - t); poly([[px - 24, py], [px + 24, py], [px, py + 58]], [main, s[2], 'ffffff', '4fc3f7', '7ed957'][i % 5]); }); }); },
      crowd() { many(3, k => many(44, i => { const x = i * 46 + k * 17, y = 960 + k * 46 + r(16), v = mix(s[1], '000000', .45 + k * .22); oval(x, y, 21, 25, v); oval(x, y + 62, 38, 46, v); if (r() > .72) { c.strokeStyle = '#' + v; c.lineWidth = 13; c.beginPath(); c.moveTo(x + 24, y + 46); c.lineTo(x + r(50, 10), y - r(84, 40)); c.stroke(); } })); },
      pitch() { box(0, 700, W, 380, down(700, 380, '2a9a4a', '0c5a26')); many(8, i => poly([[W / 2 + (i - 4) * 180, 700], [W / 2 + (i - 3.5) * 180, 700], [W / 2 + (i - 3.5) * 460, H], [W / 2 + (i - 4) * 460, H]], '#ffffff12')); c.strokeStyle = '#ffffffaa'; c.lineWidth = 6; c.beginPath(); c.ellipse(W / 2, 880, 250, 74, 0, 0, TAU); c.moveTo(0, 880); c.lineTo(W, 880); c.stroke(); },
      road() { poly([[860, 640], [1060, 640], [1900, H], [20, H]], '1c1c24'); many(7, i => { const t = i / 7, y = 640 + 440 * t * t, h = 12 + 44 * t; poly([[960 - 2 - 9 * t, y], [960 + 2 + 9 * t, y], [960 + 4 + 13 * t, y + h], [960 - 4 - 13 * t, y + h]], 'ffffff'); }); lit(() => { glow(240, 900, 300, s[2], '55'); glow(1680, 900, 300, main, '44'); }); },
      grid() { lit(() => { c.strokeStyle = '#' + main + '88'; c.lineWidth = 2.5; const y0 = 720; c.beginPath(); for (let i = -20; i <= 20; i++) { c.moveTo(W / 2 + i * 50, y0); c.lineTo(W / 2 + i * 300, H); } many(11, i => { const y = y0 + 360 * (i / 10) ** 2.1; c.moveTo(0, y); c.lineTo(W, y); }); c.stroke(); glow(W / 2, y0, 900, main, '33'); }); },
      circuit() { c.strokeStyle = '#' + main + '55'; c.lineWidth = 4; many(46, () => { let x = Math.round(r(48)) * 40, y = Math.round(r(27)) * 40; c.beginPath(); c.moveTo(x, y); many(3, i => { if (i % 2) y += (r() > .5 ? 1 : -1) * 120; else x += (r() > .5 ? 1 : -1) * 160; c.lineTo(x, y); }); c.stroke(); glow(x, y, 26, main, 'cc'); oval(x, y, 7, 7, main); }); },
      hex() { c.lineWidth = 3; for (let y = 0; y < 15; y++) for (let x = 0; x < 20; x++) { const a = x * 104 + y % 2 * 52, b = y * 90, p = [...Array(6).keys()].map(i => [a + 56 * Math.sin(i * TAU / 6), b + 56 * Math.cos(i * TAU / 6)]); c.globalAlpha = r(.3); poly(p, r() > .85 ? main : s[2]); c.globalAlpha = .4; c.strokeStyle = '#' + main + '66'; c.closePath(); c.stroke(); } c.globalAlpha = 1; },
      pixels() { many(120, () => { c.globalAlpha = r(.5, .1); box(Math.floor(r(48)) * 40, Math.floor(r(18)) * 40, 38, 38, r() > .6 ? main : s[2]); }); c.globalAlpha = 1; for (let x = 0; x < W; x += 40) { const h = Math.round(3 + 2 * Math.sin(x / 260) + r(1.6)); many(h, i => box(x, H - 40 - i * 40, 38, 38, i === h - 1 ? main : mix(s[1], ground, i % 2 ? .4 : .6))); } },
      burst() { many(24, i => { const a = i / 24 * TAU; poly([[W / 2, H / 2], [W / 2 + Math.cos(a) * 1500, H / 2 + Math.sin(a) * 1500], [W / 2 + Math.cos(a + TAU / 48) * 1500, H / 2 + Math.sin(a + TAU / 48) * 1500]], '#' + mix(s[2], 'ffffff', .3) + '55'); }); },
      dots() { for (let y = 0; y < 28; y++) for (let x = 0; x < 50; x++) { const d = Math.hypot(x / 25 - 1, y / 14 - 1); if (d > .55) oval(x * 40 + y % 2 * 20, y * 40, 13 * (d - .5), 13 * (d - .5), ground); } },
      chalk() { box(0, 0, W, H, down(0, H, s[2], s[1])); lit(() => many(60, () => { c.globalAlpha = .1; c.save(); c.translate(r(W), r(H)); c.rotate(r(.6, -.6)); box(0, 0, r(360, 90), r(26, 6), 'ffffff'); c.restore(); })); c.globalAlpha = .55; fill('ffffff'); c.font = '54px "Segoe Print","Comic Sans MS",cursive'; ['E = mc²', 'a² + b² = c²', 'π ≈ 3,14', 'H₂O', '√81 = 9', '2 × 2', 'x + y', 'S = πr²', 'А, Б, В'].forEach((t, i) => c.fillText(t, [70, 1480, 90, 1610, 60, 1520, 420, 1180, 760][i], [130, 130, 540, 520, 900, 900, 1020, 80, 90][i])); c.globalAlpha = 1; c.strokeStyle = '#8a5a2c'; c.lineWidth = 34; c.strokeRect(0, 0, W, H); },
      bricks() { for (let y = 0; y < 18; y++) for (let x = -1; x < 14; x++) { const v = mix(s[1], s[2], r()); box(x * 150 + y % 2 * 75, y * 60, 144, 54, v); box(x * 150 + y % 2 * 75, y * 60 + 46, 144, 8, mix(v, '000000', .4)); } glow(W / 2, 500, 1000, '000000', '99'); [260, 1660].forEach(x => { lit(() => { glow(x, 380, 420, 'ff8a2a', '99'); glow(x, 370, 90, 'fff0a0', 'ff'); }); box(x - 9, 400, 18, 120, '2a1408'); }); },
      arches() { const v = mix(s[1], ground, .5); [0, 330, 1330, 1660].forEach(x => { fill(down(0, H, mix(v, main, .12), v)); c.beginPath(); c.rect(x, 0, 260, H); c.moveTo(x + 40, H); c.lineTo(x + 40, 330); c.arc(x + 130, 330, 90, Math.PI, 0); c.lineTo(x + 220, H); c.fill('evenodd'); box(x - 12, 70, 284, 22, mix(v, main, .3)); }); },
      shelves() { [[40, 220], [370, 220], [1370, 220], [1700, 220]].forEach(([a, w]) => many(5, k => { const y = 300 + k * 160; let x = a + 6; box(a, y + 130, w, 16, mix(ground, main, .22)); while (x < a + w - 18) { const b = r(30, 14), h = r(122, 80); box(x, y + 130 - h, b, h, mix(['8a2a2a', '2a5a8a', '3a7a4a', 'b88a2a', '6a3a7a'][Math.floor(r(5))], ground, .25)); box(x + 2, y + 130 - h + 16, b - 4, 4, main); x += b + 2; } })); },
      tiles() { for (let y = 0; y < 9; y++) for (let x = 0; x < 16; x++) { c.globalAlpha = .25; box(x * 120 + 3, y * 120 + 3, 114, 114, (x + y) % 2 ? s[2] : mix(s[2], 'ffffff', .4)); } c.globalAlpha = 1; box(0, 960, W, 120, down(960, 120, mix(ground, main, .3), ground)); },
      checker() { many(7, k => { const y = 700 + 380 * (k / 7) ** 1.6, y2 = 700 + 380 * ((k + 1) / 7) ** 1.6, q = t => 70 + (t - 700) * .75; for (let i = -9; i < 9; i++) poly([[960 + i * q(y), y], [960 + (i + 1) * q(y), y], [960 + (i + 1) * q(y2), y2], [960 + i * q(y2), y2]], (i + k) % 2 ? mix(main, ground, .35) : ground); }); c.globalAlpha = .5; fill(main); c.font = '420px "Segoe UI Symbol","DejaVu Sans",sans-serif'; c.fillText('♞', 60, 780); c.fillText('♛', 1430, 780); c.globalAlpha = 1; },
      stitch() { const p = ['1000001', '0101010', '0010100', '1101011', '0010100', '0101010', '1000001'], z = 20; [[70, 0], [W - 210, 0]].forEach(([a]) => { for (let y = 0; y < 8; y++) p.forEach((row, j) => [...row].forEach((v, i) => { if (v === '1') { c.save(); c.translate(a + i * z + 10, y * 140 + j * z + 10); c.rotate(TAU / 8); box(-8, -8, 16, 16, (i + j) % 3 ? 'fff0d8' : '14060a'); c.restore(); } })); }); [30, 230, W - 40, W - 240].forEach(x => box(x, 0, 8, H, 'fff0d8')); glow(W / 2, H / 2, 900, s[2], '66'); },
      coral() { many(3, i => poly(ridge(980 + i * 36, 34, 2), mix(s[1], ground, .4 + i * .25))); many(26, i => { const x = i < 13 ? r(560) : r(W, 1360), h = r(360, 120), v = ['ff6a8a', 'ff9a4a', 'b86aff', '3ad8a0'][i % 4]; c.strokeStyle = '#' + mix(v, ground, .25); c.lineCap = 'round'; const grow = (x, y, a, l, w) => { if (l < 14) return; const X = x + Math.cos(a) * l, Y = y + Math.sin(a) * l; c.lineWidth = w; c.beginPath(); c.moveTo(x, y); c.lineTo(X, Y); c.stroke(); grow(X, Y, a - r(.6, .2), l * .72, w * .72); grow(X, Y, a + r(.6, .2), l * .72, w * .72); }; grow(x, 1060, -Math.PI / 2, h * .3, 20); }); },
      bubbles() { c.lineWidth = 3; many(46, () => { const a = r(30, 5), x = r(W), y = r(H); c.strokeStyle = '#ffffff55'; c.beginPath(); c.arc(x, y, a, 0, TAU); c.stroke(); oval(x - a * .35, y - a * .35, a * .2, a * .2, '#ffffff99'); }); },
      cave() { [0, 1].forEach(k => { const v = mix(s[1], ground, .4 + k * .5); const p = [[0, 0]]; for (let x = 0; x <= W; x += 60) p.push([x, (Math.abs(x - W / 2) / W) ** 2 * (900 - k * 260) + r(130)]); p.push([W, 0]); poly(p, v); poly(ridge(980 + k * 50, 60, 3, 1), v); }); lit(() => glow(W / 2, 980, 760, main, '66')); }
    };
    fill(down(0, H, ...s)); c.fillRect(0, 0, W, H);
    for (const word of layers.split(' ')) { depth++;
      if (word[0] === 'e') if (!L[word]) { const it = [...new Intl.Segmenter().segment(word.slice(1))].map(x => x.segment); c.textAlign = 'center'; [150, 380, 1560, 1790].forEach((x, i) => { const z = [200, 130, 140, 210][i]; c.font = z + 'px sans-serif'; c.fillStyle = '#' + main; c.shadowColor = '#000a'; c.shadowBlur = 30; c.fillText(it[i % it.length], x, 960 + i % 3 * 26); }); c.shadowBlur = 0; c.textAlign = 'start'; continue; }
      L[word]?.(); }
    const v = c.createRadialGradient(W / 2, H * .45, 500, W / 2, H * .45, 1250); v.addColorStop(0, '#0000'); v.addColorStop(1, '#0008'); c.fillStyle = v; c.fillRect(0, 0, W, H);
    return el;
  }
  const painted = {}; // тло малюється раз, далі його лише показують

  // ---- Рух: один холст, до 170 легких малюнків.
  const SHAPES = {
    dot(c) { const g = c.createRadialGradient(0, 0, 0, 0, 0, 40); g.addColorStop(0, c.fillStyle); g.addColorStop(.5, c.fillStyle + 'bb'); g.addColorStop(1, c.fillStyle + '00'); c.fillStyle = g; c.fillRect(-48, -48, 96, 96); },
    glow(c) { const g = c.createRadialGradient(0, 0, 0, 0, 0, 46); g.addColorStop(0, '#fff'); g.addColorStop(.22, c.fillStyle + 'dd'); g.addColorStop(1, c.fillStyle + '00'); c.fillStyle = g; c.fillRect(-48, -48, 96, 96); },
    puff(c) { const g = c.createRadialGradient(0, 0, 0, 0, 0, 46); g.addColorStop(0, c.fillStyle + '66'); g.addColorStop(1, c.fillStyle + '00'); c.fillStyle = g; c.fillRect(-48, -48, 96, 96); },
    leaf(c) { c.fill(new Path2D('M0-44C26-26 30 6 0 34C-30 6-26-26 0-44Z')); c.stroke(new Path2D('M0-36V46M0-14L14-24M0-14L-14-24M0 6L17-6M0 6L-17-6')); },
    petal(c) { c.fill(new Path2D('M0-40C34-30 30 20 0 40C-22 18-26-20-8-36L-2-26Z')); },
    flake(c) { c.lineWidth = 5; c.strokeStyle = c.fillStyle; for (let i = 0; i < 6; i++) { c.rotate(TAU / 6); c.stroke(new Path2D('M0 0V-42M0-26L12-38M0-26L-12-38M0-12L9-21M0-12L-9-21')); } },
    star(c) { c.fill(new Path2D('M0-44Q5-5 44 0Q5 5 0 44Q-5 5-44 0Q-5-5 0-44Z')); },
    gem(c) { c.fill(new Path2D('M0-42L26 0L0 42L-26 0Z')); c.fillStyle = '#fff8'; c.fill(new Path2D('M0-42L10 0L0 42L-26 0Z')); },
    heart(c) { c.fill(new Path2D('M0 38C-70-10-34-52 0-18C34-52 70-10 0 38Z')); },
    rain(c) { const g = c.createLinearGradient(0, -46, 0, 46); g.addColorStop(0, c.fillStyle + '00'); g.addColorStop(1, c.fillStyle + 'cc'); c.fillStyle = g; c.fillRect(-1.5, -46, 3, 92); },
    comet(c) { const g = c.createLinearGradient(-40, 0, 44, 0); g.addColorStop(0, c.fillStyle); g.addColorStop(1, c.fillStyle + '00'); c.fillStyle = g; c.beginPath(); c.moveTo(-40, -4); c.lineTo(46, 0); c.lineTo(-40, 4); c.arc(-40, 0, 5, 0, TAU); c.fill(); },
    ring(c) { c.strokeStyle = c.fillStyle; c.lineWidth = 4; c.globalAlpha = .7; c.beginPath(); c.arc(0, 0, 38, 0, TAU); c.stroke(); c.beginPath(); c.arc(0, 0, 28, 3.5, 4.4); c.stroke(); },
    strip(c) { c.fillRect(-16, -34, 32, 68); }, pix(c) { c.fillRect(-36, -36, 72, 72); },
    curl(c) { c.strokeStyle = c.fillStyle; c.lineWidth = 9; c.stroke(new Path2D('M-10-44C34-34 34-14-6-10S-34 14 6 18S34 40-4 44')); },
    feather(c) { c.fill(new Path2D('M4-46C30-20 20 20-2 34C-22 14-20-24 4-46Z')); c.stroke(new Path2D('M4-40Q-2 0-6 46')); }
  };
  let field, pen, bits = [], tick = 0, before = 0, playing = '';
  function sprites(what) {
    const make = (draw) => { const el = canvas(96, 96), c = el.getContext('2d'); c.translate(48, 48); draw(c); return el; };
    if (what[0] === '@') { const [shape, colors] = what.slice(1).split(':'); return colors.split(',').map(v => make(c => { c.fillStyle = '#' + v; c.strokeStyle = '#0003'; c.lineWidth = 3; SHAPES[shape](c); })); }
    const plain = what[0] === '=', main = getComputedStyle(root).getPropertyValue('--main') || '#fff';
    return [...new Intl.Segmenter().segment(plain ? what.slice(1) : what)].map(x => make(c => { c.font = '68px "Segoe UI Emoji","Noto Color Emoji",sans-serif'; c.textAlign = 'center'; c.textBaseline = 'middle'; c.fillStyle = main; c.fillText(x.segment, 0, 5); }));
  }
  const FW = 1280, FH = 720, rnd = (a, b = 0) => b + Math.random() * (a - b);
  function step(now) {
    tick = requestAnimationFrame(step); if (now - before < 30) return; const dt = Math.min(.1, (now - before) / 1000); before = now;
    if (document.hidden || document.body.classList.contains('paused') || document.querySelector('.full video')) return;
    draw(dt);
  }
  function draw(dt) {
    pen.setTransform(1, 0, 0, 1, 0, 0); pen.clearRect(0, 0, FW, FH);
    for (const b of bits) {
      b.t += dt; b.x += (b.vx + Math.cos(b.t * b.f) * b.sway * 9) * dt; b.y += b.vy * dt; if (!b.rock) b.a += b.spin * dt;
      const m = b.size; if (b.y > FH + m) { b.y = -m; b.x = rnd(FW); } else if (b.y < -m * 1.01 && b.vy < 0) { b.y = FH + m; b.x = rnd(FW); }
      if (b.x > FW + m) { b.x = -m; if (!b.vy) b.y = rnd(FH); } else if (b.x < -m) b.x = FW + m;
      const a = b.a + (b.rock ? Math.sin(b.t * b.f) * b.rock : 0), k = Math.cos(a), n = Math.sin(a), z = b.size / 96;
      pen.globalAlpha = b.alpha * (b.tw ? .35 + .65 * Math.abs(Math.sin(b.t * b.f * 1.3)) : 1); pen.globalCompositeOperation = b.glow ? 'lighter' : 'source-over';
      pen.setTransform(k * z, n * z, -n * z, k * z, b.x, b.y); pen.drawImage(b.el, -48, -48);
    }
  }
  // Назви через пробіл, після двокрапки скільки: 'lystia doshch:.5'. Або просто емодзі: '🍕🌶'. '' без руху.
  function play(names = '') {
    names = [...new Set(names.split(' '))].join(' ').trim(); if (names === playing) return; playing = names; cancelAnimationFrame(tick); bits = [];
    if (!names || root.hasAttribute('data-still') && calm) { field?.remove(); field = null; return; }
    for (const word of names.split(' ')) { const [name, count = 1] = word.split(':');
      const [what, n, size, vy, vx, sway, spin, flags = ''] = (fx[name] || name + '|20|48|9|0|4|40').split('|').map((x, i) => i && i < 7 ? +x : x), art = sprites(what);
      for (let i = 0; i < n * count; i++) { const z = rnd(1.25, .55); bits.push({ el: art[i % art.length], x: rnd(FW), y: rnd(FH), size: size * z, vy: vy * 7 * z, vx: vx * 7 * z, sway, f: rnd(1.6, .6), t: rnd(9), a: spin > 30 ? rnd(TAU) : 0, rock: spin > 30 ? 0 : spin / 57, spin: spin / 57 * (i % 2 ? 1 : -1) * z, alpha: Math.min(1, .45 + z * .45), tw: flags.includes('t'), glow: flags.includes('g') });
        if (what.startsWith('@comet')) bits[bits.length - 1].a = Math.atan2(-vy, -vx); }
    }
    if (!field) { field = canvas(FW, FH); field.id = 'fx'; field.setAttribute('aria-hidden', 'true'); pen = field.getContext('2d'); }
    const b = document.getElementById('back'); if (b) b.after(field); else document.body.prepend(field);
    draw(0); if (!calm && !root.hasAttribute('data-still')) { before = performance.now(); tick = requestAnimationFrame(step); }
  }

  // ---- Світ: кольори, шрифт і картки одразу. '' повертає власну тему гри.
  let world = '';
  function dress(name = '') {
    if (name === world) return; world = name;
    const vars = '--bg --glow --glow2 --panel --ink --dim --main --on-main --display --round'.split(' ');
    if (!worlds[name]) { vars.forEach(v => root.style.removeProperty(v)); delete root.dataset.kartky; return; }
    const [sky, ground, main, , , look, font] = worlds[name].split('|'), s = sky.split(' '), dark = mix(s[0], ground, .5);
    const set = [dark, s[2], s[1], mix(dark, s[1], .62), 'ffffff', mix('ffffff', main, .32), main, lum(main) > 130 ? '140c02' : 'ffffff'];
    vars.forEach((v, i) => root.style.setProperty(v, i < 8 ? '#' + set[i] : i < 9 ? FONTS[font] : ROUND[look])); root.dataset.kartky = look;
  }
  const kartky = (name = part(world, 5)) => { if (name) { root.dataset.kartky = name; root.style.setProperty('--round', ROUND[name] ?? 2); } else { delete root.dataset.kartky; root.style.removeProperty('--round'); } };
  const rukh = name => { if (name) root.dataset.rukh = name; else delete root.dataset.rukh; };
  const tlo = name => (painted[name] ||= paint(name));

  const css = document.createElement('style'), u = n => `calc(${n} * var(--u))`, all = ':is(.board button:not(.done),.option,.list li,.team)', K = n => `[data-kartky=${n}] ${all}`;
  css.textContent = `#fx{position:fixed;inset:0;z-index:-1;width:100%;height:100%;pointer-events:none}#back canvas{width:100%;height:100%;object-fit:cover;animation:zoom 40s ease-in-out infinite alternate}#back.svit::after{background:radial-gradient(color-mix(in srgb,var(--bg) 62%,#0000),color-mix(in srgb,var(--bg) 24%,#0000) 62%,#0000)}
.svit~* :is(.title,.note,.kicker){text-shadow:0 0 .35em var(--bg),0 .05em .2em var(--bg)}
${K('sklo')}{background:linear-gradient(150deg,#ffffff38,#ffffff12 50%,#ffffff20),color-mix(in srgb,var(--c,var(--panel)) 45%,#0006);border:${u(.2)} solid #ffffff55;box-shadow:0 ${u(1)} ${u(3)} #0006,inset 0 ${u(.2)} 0 #ffffff66}
${K('neon')}{background:#07041acc;border:${u(.35)} solid var(--c,var(--main));box-shadow:0 0 ${u(2)} var(--c,var(--main)),inset 0 0 ${u(1.6)} color-mix(in srgb,var(--c,var(--main)) 45%,#0000)}
${K('ekran')}{background:repeating-linear-gradient(#ffffff0c 0 ${u(.2)},#0000 0 ${u(.6)}),linear-gradient(color-mix(in srgb,var(--c,var(--glow)) 60%,var(--bg)),color-mix(in srgb,var(--c,var(--glow2)) 35%,var(--bg)));border:${u(.25)} solid color-mix(in srgb,var(--c,var(--main)) 70%,#fff);box-shadow:inset 0 0 ${u(3)} #0008}
${K('papir')}{background:linear-gradient(#fff9e8,#f1e2bd);color:#33200c;border:0;border-left:${u(.9)} solid var(--c,#b8452c);text-shadow:none;box-shadow:0 ${u(.8)} ${u(1.6)} #0007}
${K('derevo')}{background:repeating-linear-gradient(2deg,#0002 0 ${u(.25)},#0000 0 ${u(1.3)}),linear-gradient(#a8693a,#6a3b1a);color:#fff2d6;border:${u(.45)} solid #4a270f;border-bottom-color:var(--c,#4a270f);text-shadow:0 ${u(.2)} 0 #0008;box-shadow:0 ${u(.7)} ${u(1.4)} #0008,inset 0 ${u(.2)} 0 #ffffff33}
${K('kamin')}{background:radial-gradient(circle at 20% 20%,#ffffff22,#0000 40%),linear-gradient(150deg,#77747f,#3d3a47);color:#fff6e0;border:0;border-bottom:${u(.8)} solid var(--c,#24222c);text-shadow:0 ${u(.25)} 0 #000a;box-shadow:inset 0 ${u(.4)} 0 #ffffff33,inset 0 ${u(-.6)} ${u(1)} #0008,0 ${u(.6)} ${u(1.4)} #0008}
${K('metal')}{background:linear-gradient(170deg,#5c6b78,#26313b 48%,#46545f);color:#fff;border:${u(.3)} solid #93a5b3;border-left:${u(1)} solid var(--c,var(--main));text-shadow:0 ${u(.2)} 0 #000;box-shadow:0 ${u(.7)} ${u(1.6)} #0009}
${K('zoloto')}{background:linear-gradient(color-mix(in srgb,var(--c,var(--panel)) 60%,#1a0c04),#120804);border:${u(.35)} solid;border-image:linear-gradient(135deg,#fff3b8,#b8862a 45%,#ffe08a) 1;box-shadow:0 ${u(.8)} ${u(2)} #0009}
${K('lid')}{background:linear-gradient(160deg,#e8faffcc,#6fb7e6aa 55%,#bfe9ffcc);color:#06284a;border:${u(.25)} solid #fff;border-bottom:${u(.7)} solid var(--c,#fff);text-shadow:none;box-shadow:0 ${u(.7)} ${u(2)} #04204a99}
${K('komiks')}{background:var(--c,#fff);color:#0a0a14;border:${u(.55)} solid #0a0a14;text-shadow:none;box-shadow:${u(.8)} ${u(.8)} 0 #0a0a14}
${K('doshka')}{background:#0002;color:#fffbe8;border:${u(.35)} dashed #ffffffb8;border-bottom-color:var(--c,#ffffffb8);text-shadow:none;box-shadow:none}
[data-kartky] .option.right{background:var(--main)!important;color:var(--on-main)!important;text-shadow:none}[data-kartky] .team.hot{background:var(--c)!important;color:#0b0f1e!important;text-shadow:none}body:has(.svit)::before,body:has(.svit)::after{display:none}[data-kartky]:is([data-kartky=papir],[data-kartky=lid],[data-kartky=komiks]) .list :is(b,span){color:inherit}
[data-rukh] .s:not(.still),[data-rukh] .board{animation:.6s cubic-bezier(.2,.9,.3,1) both}[data-rukh=zoom] :is(.s:not(.still),.board){animation-name:r-zoom}[data-rukh=slide] :is(.s:not(.still),.board){animation-name:r-slide}[data-rukh=flip] :is(.s:not(.still),.board){animation-name:r-flip}[data-rukh=drop] :is(.s:not(.still),.board){animation-name:r-drop}[data-rukh=swing] :is(.s:not(.still),.board){animation-name:r-swing}[data-rukh=blur] :is(.s:not(.still),.board){animation-name:r-blur}
@keyframes r-zoom{from{opacity:0;transform:scale(1.5)}}@keyframes r-slide{from{opacity:0;transform:translateX(60%)}}@keyframes r-flip{from{opacity:0;transform:perspective(120vh) rotateX(-80deg)}}@keyframes r-drop{from{opacity:0;transform:translateY(-70%)}60%{transform:translateY(4%)}}@keyframes r-swing{from{opacity:0;transform:rotate(-14deg) translateY(30%)}60%{transform:rotate(3deg)}}@keyframes r-blur{from{opacity:0;filter:blur(3vh)}}`;
  document.head.append(css);
  const part = (name, i) => worlds[name]?.split('|')[i] || '';
  return { worlds, fx, kartky: Object.keys(ROUND), rukhy: MOVES.split(' '), dress, play, tlo, setKartky: kartky, setRukh: rukh, fxOf: n => part(n, 4), musicOf: n => part(n, 7) };
})();
