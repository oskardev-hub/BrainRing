// Projector and AI-made games (as sezon.js in their ZIP). All geometry is local and disposable. No media or game-state requests.
(() => {
  'use strict';
  // The pult draws its scene once, sharp for this screen, and leaves it still:
  // a host needs a quick panel. The hall keeps the moving 960x540 scene.
  const pult = !!document.currentScript && 'pult' in document.currentScript.dataset;
  const K = pult ? Math.min(3, Math.max(1, Math.max(innerWidth / 960, innerHeight / 540) * (devicePixelRatio || 1))) : 1;
  const cv = () => Object.assign(document.createElement('canvas'), { width: Math.round(960 * K), height: Math.round(540 * K) });
  const pen = (canvas, options) => {
    const ctx = canvas.getContext('2d', options);
    if (ctx) ctx.setTransform(K, 0, 0, K, 0, 0);
    return ctx;
  };
  function winter(main) {
    const w = 1920,
      h = 1080,
      { sin, cos, PI } = Math;
    let c = main;
    let seed = 205;
    function r() {
      seed = (seed * 16807) % 2147483647;
      return seed / 2147483647;
    }
    function grad(g, ...cols) {
      cols.forEach((v, i) => g.addColorStop(i / (cols.length - 1), v));
      return g;
    }
    function dot(x, y, r, f) {
      c.fillStyle = f;
      c.beginPath();
      c.arc(x, y, r, 0, PI * 2);
      c.fill();
    }
    function glow(x, y, s, f) {
      dot(x, y, s, grad(c.createRadialGradient(x, y, 0, x, y, s), f, 'transparent'));
    }
    function poly(f, ...a) {
      c.fillStyle = f;
      c.beginPath();
      for (let i = 0; i < a.length; i += 2) c.lineTo(a[i], a[i + 1]);
      c.closePath();
      c.fill();
    }

    const sky = document.createElement('canvas');
    sky.width = 320 * K;
    sky.height = 180 * K;
    const small = sky.getContext('2d');
    small.scale(K / 6, K / 6);
    let last = -1;
    function updateSky(t) {
      if (last >= 0 && Math.abs(t - last) < 0.06) return;
      last = t;
      c = small;
      night(t);
      c = main;
    }

    function night(t) {
      seed = 205;
      c.fillStyle = grad(
        c.createLinearGradient(0, 0, 0, 900),
        '#030920',
        '#0e2254',
        '#295888',
        '#93d9ed',
        '#33467e',
      );
      c.fillRect(0, 0, w, h);
      c.globalCompositeOperation = 'lighter';
      for (let j = 0; j < 3; j++) {
        c.filter = 'none';
        for (let x = -40; x < w + 40; x += 6) {
          let y =
              177 +
              96 * j +
              35 * sin(t + j + x / 220) +
              82 * sin(x / 260 + j * 2 + t) +
              52 * sin(x / 149 + j * 1.2 - t) +
              26 * cos(x / 85 + j),
            l = 180 + 140 * r() + 80 * sin(x / 160);
          c.globalAlpha = (0.24 + 0.23 * r()) * (0.6 + 0.37 * cos(x / 204 + j * 2 - t * 2));
          c.fillStyle = grad(
            c.createLinearGradient(x, y - l, x, y + 18),
            '#00000000',
            j === 1 ? '#885aff55' : '#3375fe55',
            j === 1 ? '#985fff' : '#23ffc7',
            '#00000000',
          );
          poly(c.fillStyle, x, y + 22, x + 8, y + 22, x + 100 - x * 0.13, y - l, x + 92 - x * 0.13, y - l);
        }
      }
      c.filter = 'none';
      c.globalAlpha = 1;
      c.globalCompositeOperation = 'source-over';
    }
    const front = cv();
    c = pen(front);
    c.scale(0.5, 0.5);
    for (let i = 0; i < 540; i++) {
      let x = r() * w,
        y = r() * 670;
      dot(x, y, r() * 1.5, '#ffffffaa');
      if (i % 42 === 0) {
        c.globalAlpha = 0.55 + 0.45 * sin(i);
        glow(x, y, 12, '#72ceff');
        poly(
          'white',
          x - 6,
          y,
          x - 1,
          y - 1,
          x,
          y - 9,
          x + 1,
          y - 1,
          x + 6,
          y,
          x + 1,
          y + 1,
          x,
          y + 9,
          x - 1,
          y + 1,
        );
        c.globalAlpha = 1;
      }
    }
    c.globalAlpha = 1;
    for (let j = 0; j < 3; j++) {
      let a = [],
        snow = [],
        q = 0;
      for (let x = 0; x <= w; x += 6) {
        q = q * 0.93 + 6 * r() - 3;
        let y =
          600 +
          j * 97 +
          70 * sin(x / 210 + j) +
          36 * cos(x / 80 + j) +
          14 * sin(x / 37) +
          q -
          95 * Math.abs(x / 960 - 1);
        a.push(x, y);
        snow.unshift(x, y + 3 + 13 * r() + 12 * sin(x / 40));
      }
      poly(['#6287ac', '#355881', '#193455'][j], ...a, w, h, 0, h);
      poly(['#bdddf4', '#87b4d3', '#567699'][j], ...a, ...snow);
    }
    function pine(x, y, H, col, ice) {
      c.fillStyle = col;
      c.fillRect(x - H * 0.014, y - H, H * 0.028, H);
      for (let i = 0; i < 17; i++) {
        let Y = y - H + i * H * 0.052,
          L = H * (0.035 + i * 0.011);
        for (let s of [-1, 1]) {
          let X = x + s * L * (0.8 + r() * 0.45);
          poly(
            col,
            x,
            Y,
            X,
            Y + L * 0.76 + H * 0.037,
            x + s * L * 0.54,
            Y + L * 0.8,
            x,
            Y + L * 0.83 + H * 0.06,
          );
          poly(ice, x, Y, X, Y + L * 0.76 + H * 0.037, (x + X) / 2, Y + L * 0.5 + H * 0.04, x, Y + H * 0.055);
        }
      }
    }
    for (let j = 0; j < 3; j++)
      for (let i = 0; i < 145; i++) {
        let x = r() * w;
        pine(
          x,
          790 + 54 * j + 40 * sin(x / 290 + j),
          35 + 95 * r() + j * 25,
          ['#355e82', '#1b4066', '#092648'][j],
          ['#7cacc8', '#587fa8', '#3a6086'][j],
        );
      }
    c.fillStyle = grad(c.createLinearGradient(0, 780, 0, 1080), '#82b5d8', '#326299', '#051833');
    c.beginPath();
    c.moveTo(0, 770);
    c.bezierCurveTo(570, 900, 1250, 758, 1920, 829);
    c.lineTo(w, h);
    c.lineTo(0, h);
    c.fill();
    for (let i = 0; i < 240; i++) {
      let x = r() * w,
        y = 860 + r() * 150;
      c.fillStyle = '#e9ffff32';
      c.fillRect(x, y, r() * 80, 1);
    }
    function house(x, y, s) {
      c.save();
      c.translate(x, y);
      c.scale(s, s);
      glow(0, -15, 160, '#ffbd5866');
      c.fillStyle = '#301e2d';
      c.fillRect(-55, -50, 110, 50);
      poly('#442431', -56, -48, 0, -96, 56, -48);
      poly('#dbf3ff', -70, -40, 0, -108, 70, -40, 51, -44, 0, -89, -51, -44);
      for (let x of [-34, 0, 34]) {
        c.fillStyle = '#ffdd88';
        c.fillRect(x - 7, -33, 14, 21);
        glow(x, -22, 34, '#ff9b28cc');
        c.fillStyle = '#512718';
        c.fillRect(x, -33, 1, 21);
        c.fillRect(x - 7, -24, 14, 1);
      }
      c.restore();
    }
    house(490, 823, 1.2);
    house(620, 825, 0.7);
    house(1400, 810, 0.85);
    for (let s of [1, -1])
      for (let i = 0; i < 13; i++) {
        let d = 440 - i * 36;
        pine(s === 1 ? d : w - d, 920 + r() * 100, 170 + (440 - d) * 1.14 + 145 * r(), '#04142b', '#2e5075');
      }
    glow(960, 700, 340, '#02173d99');
    c = main;
    const flakes = [];
    for (let i = 0; i < 340; i++) {
      const z = r() ** 2;
      flakes.push({ x: r() * w, y: r(), z, phase: r() * PI * 2, n: z > 0.89 ? 1 : z > 0.42 ? 2 : 3 });
    }
    const lamps = [];
    for (let side of [-1, 1])
      for (let row = 0; row < 5; row++) {
        const span = 105 + row * 52;
        const points = [];
        for (let d = 0; d <= span; d += 4) {
          let x = side === 1 ? d : w - d,
            y = 371 + row * 104 + 0.61 * d + 41 * sin((PI * d) / span);
          points.push([x, y]);
          if (d % 32 === 12) lamps.push({ x, y, phi: d / 63 + row * 1.3 + side });
        }
        const ctx = front.getContext('2d');
        ctx.beginPath();
        for (let [x, y] of points) ctx.lineTo(x, y);
        ctx.lineWidth = 2;
        ctx.strokeStyle = '#031534';
        ctx.stroke();
      }
    return (u) => {
      c.save();
      c.scale(0.5, 0.5);
      const t = u * 2 * PI;
      updateSky(t);
      c.drawImage(sky, 0, 0, w, h);
      c.drawImage(front, 0, 0, w, h);
      c.globalCompositeOperation = 'lighter';
      for (let [x, y, z] of [
        [490, 823, 1.2],
        [620, 825, 0.7],
        [1400, 810, 0.85],
      ]) {
        for (let m = -1; m < 2; m++) {
          c.globalAlpha = 0.48 + 0.21 * sin(t * 3 + m + x) + 0.14 * sin(t * 7 + x);
          glow(x + m * 34 * z, y - 23 * z, 55 * z, '#ff972a');
        }
        for (let q = 0; q < 14; q++) {
          let a = 0.5 + 0.5 * sin(q * 52 + t * 2 + x);
          c.globalAlpha = 0.11 * a;
          c.fillStyle = '#ffca60';
          c.fillRect(x - 28 + 13 * cos(q * 6.7 + t * 2), y + 13 + q * 4, 42 + 20 * a, 2);
        }
      }
      for (let { x, y, phi } of lamps) {
        let b = 0.5 + 0.5 * cos(t * 3 - phi);
        c.globalAlpha = 0.35 + 0.65 * b;
        glow(x, y, 27 + b * 13, '#ff9324');
        glow(x, y, 11, '#ffcd4a');
        dot(x, y, 4.3, '#ffefd0');
      }
      c.globalAlpha = 0.65;
      glow(960, 462, 160 + 50 * sin(3 * t), '#6ce6ff66');
      c.globalCompositeOperation = 'source-over';
      for (let { x, y, z, phase, n } of flakes) {
        let track = h / n,
          fall = (y + u) % 1;
        for (let j = 0; j < n; j++) {
          let yy = (fall + j) * track;
          if (yy < -20 || yy > h + 20) continue;
          let xx = x + sin(phase + 2 * PI * fall) * 34 + sin(t * 2 + phase) * 13 + 68 * fall;
          xx = (xx + w) % w;
          c.globalAlpha = (0.38 + 0.52 * z) * Math.min(1, fall * 14, (1 - fall) * 14);
          let radius = 1.3 + z * 4;
          if (z > 0.9) {
            glow(xx, yy, radius * 2.6, '#e5faff');
            c.globalAlpha *= 0.6;
          }
          dot(xx, yy, radius, '#f5ffff');
        }
      }
      c.globalAlpha = 1;
      c.restore();
    };
  }
  function landscape(main, name) {
    let c = main,
      seed = 11,
      S,
      U,
      A,
      back,
      front,
      water,
      light,
      shade,
      mid;
    const { cos, sin, PI, pow, abs } = Math,
      T = 2 * PI,
      R = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
    function grad(g, ...colors) {
      colors.forEach((x, i) => g.addColorStop(i / (colors.length - 1), x));
      return g;
    }
    const sky = (a, b, ...p) => grad(c.createLinearGradient(0, a, 0, b), ...p);
    function rect(x, y, w, h, f) {
      c.fillStyle = f;
      c.fillRect(x, y, w, h);
    }
    function oval(x, y, w, h, f, a = 0) {
      c.fillStyle = f;
      c.beginPath();
      c.ellipse(x, y, w, h, a, 0, T);
      c.fill();
    }
    function glow(x, y, w, h, f) {
      c.save();
      c.translate(x, y);
      c.scale(w, h);
      rect(-1, -1, 2, 2, grad(c.createRadialGradient(0, 0, 0, 0, 0, 1), f, f.slice(0, 7) + '00'));
      c.restore();
    }
    function poly(f, ...p) {
      c.beginPath();
      for (let i = 0; i < p.length; i += 2) c.lineTo(p[i], p[i + 1]);
      c.closePath();
      c.fillStyle = f;
      c.fill();
    }
    function line(f, b, ...p) {
      c.beginPath();
      for (let i = 0; i < p.length; i += 2) c.lineTo(p[i], p[i + 1]);
      c.strokeStyle = f;
      c.lineWidth = b;
      c.stroke();
    }
    function curve(f, b, ...p) {
      c.beginPath();
      c.moveTo(p[0], p[1]);
      c.quadraticCurveTo(...p.slice(2));
      c.strokeStyle = f;
      c.lineWidth = b;
      c.stroke();
    }
    function local(x, y, s, a, fn) {
      c.save();
      c.translate(x, y);
      c.rotate(a);
      c.scale(s, s);
      fn();
      c.restore();
    }
    function flower(x, y, s, col, a) {
      local(x, y, s, a, () => {
        for (let j = 0; j < 5; j++) {
          c.rotate(T / 5);
          oval(0, -0.57, 0.39, 0.57, col);
          oval(0.06, -0.38, 0.07, 0.29, '#e2538255');
        }
        oval(0, 0, 0.22, 0.22, '#ffce68');
      });
    }
    function leaf(x, y, s, col, a) {
      local(x, y, s, a, () => {
        poly(
          col,
          0,
          -1,
          0.2,
          -0.58,
          0.39,
          -0.68,
          0.33,
          -0.18,
          0.78,
          -0.45,
          0.72,
          -0.18,
          1,
          -0.12,
          0.57,
          0.33,
          0.63,
          0.57,
          0.08,
          0.52,
          0,
          0.95,
          -0.07,
          0.52,
          -0.63,
          0.57,
          -0.57,
          0.33,
          -1,
          -0.12,
          -0.72,
          -0.18,
          -0.78,
          -0.45,
          -0.33,
          -0.18,
          -0.39,
          -0.68,
          -0.2,
          -0.58,
        );
        line('#80321788', 0.054, 0, 0.55, 0, -0.55);
      });
    }
    function hills() {
      for (let j = 0; j < 4; j++) {
        const colors = S
          ? ['#b298c2', '#967ead', '#716994', '#484d75']
          : U
            ? ['#cc7381', '#9c5571', '#633d64', '#353252']
            : ['#d27b52', '#ac5240', '#7f3a37', '#4e2730'];
        let p = [],
          q = 0;
        for (let x = -2; x < 966; x += 2) {
          q = q * 0.9 + R() * 4 - 2;
          let y =
            water -
            10 -
            (4 - j) * (U ? 16 : 26) +
            sin(x * 0.014 + j * 2.9) * 20 +
            cos(x * 0.031 + j) * 8 +
            q +
            54 * sin((x / 960) * PI);
          if (U) y += 64;
          p.push(x, y);
          if (A && j > 0) oval(x, y, 3 + R() * 6, R() * 13, colors[j]);
        }
        poly(colors[j], ...p, 964, water + 12, -2, water + 12);
      }
    }
    function pagoda(x, y, s) {
      local(x, y, s, 0, () => {
        for (let i = 0; i < 4; i++) {
          let w = 39 - i * 6,
            Y = -i * 25;
          rect(-w * 0.65, Y - 20, w * 1.3, 24, '#47264c');
          for (let k = -2; k <= 2; k++) rect(k * w * 0.23 - 2, Y - 13, 4, 9, '#ffc390');
          poly(
            '#382548',
            -w - 10,
            Y - 23,
            -w * 0.55,
            Y - 24,
            0,
            Y - 42,
            w * 0.55,
            Y - 24,
            w + 10,
            Y - 23,
            w,
            Y - 17,
            0,
            Y - 15,
            -w,
            Y - 17,
          );
          line('#ffaea1', 1, -w - 10, Y - 23, 0, Y - 19, w + 10, Y - 23);
        }
        line('#422748', 2, 0, -108, 0, -145);
        oval(0, -128, 3, 4, '#422748');
      });
    }
    function branches(side, autumn) {
      c.save();
      if (side) {
        c.translate(960, 0);
        c.scale(-1, 1);
      }
      const colors = autumn
        ? ['#a63314', '#d14915', '#ff781c', '#ffac23', '#ffd05b']
        : ['#b74a7d', '#e7729d', '#ff9eb7', '#ffd1d9', '#fff1e2'];
      function branch(x, y, a, L, w, d) {
        let X = x + L * cos(a),
          Y = y + L * sin(a);
        let bend = (R() - 0.5) * L * 0.5;
        curve(autumn ? '#341727' : '#402043', w, x, y, (x + X) / 2 + bend, (y + Y) / 2, X, Y);
        if (d > 0) {
          for (let j = 0; j < 2; j++)
            branch(X, Y, a + (j ? 1 : -1) * (0.3 + 0.54 * R()), L * (0.61 + 0.21 * R()), w * 0.61, d - 1);
        }
        if (d < 3) {
          for (let j = 0; j < 50; j++) {
            let dx = (R() - 0.5) * 72,
              dy = (R() - 0.5) * 42;
            let col = colors[Math.max(0, Math.min(4, Math.floor(2.6 - dy / 14 + R() * 2 - 1)))];
            oval(X + dx, Y + dy, 3 + R() * 8, 2 + R() * 6, col, R() * PI);
          }
          for (let j = 0; j < 10; j++)
            (autumn ? leaf : flower)(
              X + R() * 76 - 38,
              Y + R() * 56 - 28,
              3 + R() * 6,
              colors[2 + Math.floor(R() * 3)],
              R() * 6,
            );
        }
      }
      if (autumn) {
        for (let i = 0; i < 9; i++) {
          let x = i * 26;
          line('#5d2825', 4 + R() * 10, x, 420, x + R() * 38 - 19, 120);
          for (let j = 0; j < 68; j++)
            oval(
              x + R() * 74 - 37,
              100 + R() * 166,
              R() * 13,
              4 + R() * 8,
              colors[Math.floor(R() * 4)],
              R() * 3,
            );
        }
        branch(-16, 510, -1.41, 196, 44, 4);
        branch(-8, 300, -0.75, 103, 20, 4);
      } else {
        branch(-35, 318, -1.15, 100, 24, 4);
        branch(-40, 108, -0.4, 105, 14, 4);
      }
      branch(-20, 0, 0.13, side ? 96 : 92, 12, 4);
      c.restore();
    }
    function lamp(x, y, s) {
      local(x, y, s, 0, () => {
        rect(-3, -110, 6, 111, '#2f1722');
        rect(-7, -14, 14, 14, '#2f1722');
        poly('#251526', -12, -139, 12, -139, 8, -106, -8, -106);
        poly('#ffdb73', -9, -136, 9, -136, 6, -110, -6, -110);
        line('#602626', 1.6, 0, -139, 0, -108);
        poly('#2a1621', -17, -139, 0, -153, 17, -139);
        oval(0, -153, 3, 4, '#291725');
      });
    }
    function palm(x, y, s, dir, t) {
      local(x, y, s, 0, () => {
        c.scale(dir, 1);
        let f = '#101731';
        for (let i = 0; i < 48; i++) {
          let k = i / 48;
          line(f, 21 - 14 * k, 76 * k * k, -k * 275, 76 * (k + 0.023) ** 2, -(k + 0.023) * 275);
        }
        c.translate(76, -275);
        for (let j = 0; j < 10; j++) {
          let angle = -PI * 0.99 + j * 0.344 + 0.05 * sin(t + j),
            L = 136 + 26 * cos(j * 11);
          function point(k) {
            return [
              L * cos(angle) * k,
              L * sin(angle) * k * 0.69 + 74 * k * k + 9 * sin(t + j + k * 3) * k * k,
            ];
          }
          for (let i = 0; i < 31; i++) {
            let k = i / 31,
              [a, b] = point(k),
              [x1, y1] = point(k + 0.05);
            let q = sin(k * PI) * (0.87 + 0.14 * sin(i * 8 + j)) * 32;
            line(f, 3, a, b, x1, y1);
            for (let z of [-1, 1])
              poly(
                f,
                a,
                b,
                x1,
                y1,
                x1 + cos(angle) * q + sin(angle) * q * z,
                y1 + q * (0.68 + z * 0.52 * cos(angle)) + k * 5,
              );
          }
        }
      });
    }
    function init(name) {
      S = name === 'spring';
      U = name === 'summer';
      A = name === 'autumn';
      seed = 314;
      water = U ? 313 : S ? 353 : 374;
      [light, mid, shade] = S
        ? ['#ffe9f5', '#fe7daa', '#902771']
        : U
          ? ['#fff5ab', '#ffaa34', '#e04420']
          : ['#fff5bc', '#ff9e27', '#9c270b'];

      back = cv();
      front = cv();
      c = pen(back);
      rect(
        0,
        0,
        960,
        540,
        sky(
          0,
          water,
          ...(S
            ? ['#433874', '#a67bc0', '#f796b1', '#ffcfbf', '#ffdbb5']
            : U
              ? ['#180e47', '#673e91', '#da537f', '#ff8559', '#ffd271']
              : ['#531e36', '#cf5530', '#ffac3b', '#ffda85', '#ffeca9']),
        ),
      );
      let X = S ? 640 : U ? 633 : 328,
        Y = U ? 282 : S ? 175 : 198;
      glow(X, Y, 260, 205, '#fff293aa');
      oval(X, Y, U ? 59 : 39, U ? 59 : 39, sky(Y - 53, Y + 54, '#ffffd2', '#ffcb6c'));
      for (let i = 0; i < 46; i++) {
        let x = R() * 960,
          y = 60 + R() * 195;
        glow(x, y, R() * 110, 1 + R() * 5, '#fff4db3a');
      }
      if (S) {
        poly('#9278aa', 354, 305, 658, 141, 917, 304);
        poly('#fff1eb', 571, 188, 658, 141, 744, 194, 684, 173, 698, 191, 646, 168, 607, 187, 622, 168);
      }
      hills();
      if (S) {
        pagoda(726, 339, 0.93);
        pagoda(208, 342, 0.59);
      }
      c = pen(front);
      if (!U) {
        branches(0, A);
        branches(1, A);
      }
      for (let side = 0; side < 2; side++) {
        c.save();
        if (side) {
          c.translate(960, 0);
          c.scale(-1, 1);
        }
        const f = S ? '#362446' : U ? '#10172d' : '#331622';
        poly(f, 0, 395, 70, 416, 190, 449, 320, 510, 480, 540, 0, 540);
        for (let j = 0; j < 490; j++) {
          let x = R() * 315,
            y = 410 + x * 0.33 + R() * 70;
          if (U) {
            poly(f, x, y, x + R() * 26 - 10, y - R() * 52, x + 6, y);
            continue;
          }
          oval(x, y, 7, 4, f);
          if (j % 3 === 0)
            (S ? flower : leaf)(
              x,
              y - 4,
              2 + R() * 5,
              S
                ? ['#f792bf', '#fff0dd', '#ef588c'][(j % 7) % 3]
                : ['#ca4111', '#ff9518', '#e9690c'][(j % 7) % 3],
              R() * 6,
            );
        }
        c.restore();
      }
      if (A) {
        for (let [x, y, s] of [
          [175, 450, 1.12],
          [248, 448, 0.72],
          [786, 448, 1.05],
          [718, 432, 0.63],
        ])
          lamp(x, y, s);
      }
      c = main;
    }
    init(name);
    return (u) => {
      let t = T * u;
      seed = 949;
      c.drawImage(back, 0, 0, 960, 540);
      let y = water;
      c.save();
      c.beginPath();
      c.rect(0, y, 960, 540 - y);
      c.clip();
      c.translate(0, y);
      c.scale(1, -0.6);
      c.drawImage(back, 0, -y, 960, 540);
      c.restore();
      rect(
        0,
        y,
        960,
        540 - y,
        sky(
          y,
          540,
          ...(U
            ? ['#45116044', '#2c306a99', '#042949', '#050f2a']
            : S
              ? ['#e689bb44', '#684b92ad', '#251c49']
              : ['#e0772066', '#7c2a22bb', '#200f22']),
        ),
      );
      for (let i = 0; i < 500; i++) {
        let k = R(),
          a = R() * T,
          x = R() * 960 + 8 * sin(t * 2 + a),
          Y = y + k * (540 - y) + 2 * sin(a + t * 3);
        if (i % 3 === 0) x = (A ? 328 : 637) + (R() - 0.5) * (70 + 248 * k) + 13 * cos(t * 2 + a);
        c.globalAlpha = (0.24 + 0.21 * cos(t * 3 + a)) * (1 - 0.58 * k);
        oval(x, Y, (2 + R() * 21) * (1 + 0.36 * sin(a + t * 2)), 0.5 + k, i % 3 === 0 ? '#fff2ab' : '#ffdad6');
      }
      c.globalAlpha = 1;
      if (U) {
        for (let j = 0; j < 5; j++) {
          let a = (u + j / 5) % 1;
          c.globalAlpha = 0.65 * sin(PI * a);
          for (let x = 0; x < 960; x += 3) {
            let v = 318 + pow(a, 1.6) * 187 + sin(x * 0.027 + T * a) * 6 + sin(x * 0.062 + t) * 2;
            rect(x, v, 3, 1.1 + R() * 2, '#ffcb9a');
            if (R() < 0.4) rect(x, v + 6, 4, 1, '#ffc7b4');
          }
        }
        c.globalAlpha = 1;
        local(692 + 24 * cos(t), 366 + 2 * cos(t * 4), 1, sin(t * 4) * 0.055, () => {
          poly('#301633', -32, -5, 32, -5, 22, 2, -23, 2);
          line('#341538', 2, 0, -5, 0, -67);
          poly('#fff1cb', -3, -64, -25, -10, -3, -10);
          poly('#fb9160', 3, -52, 26, -10, 3, -10);
        });
        for (let i = 0; i < 7; i++) {
          let k = (u + i * 0.046) % 1,
            x = 80 + 790 * k,
            Y = 153 - 38 * sin(k * PI) + 18 * sin(i * 7) + 8 * cos(t * 2 + i);
          c.globalAlpha = sin(k * PI);
          let b = 7 * cos(t * 6 + i);
          curve('#381d45', 1.8, x - 11, Y + b, x - 6, Y - 5, x, Y + 2);
          curve('#381d45', 1.8, x, Y + 2, x + 6, Y - 5, x + 11, Y + b);
        }
        c.globalAlpha = 1;
        palm(-11, 440, 1.03, 1, t);
        palm(973, 452, 0.89, -1, t);
        palm(957, 448, 0.59, -1, t + 0.4);
      } else {
        for (let i = 0; i < 10; i++)
          glow(480 + 445 * sin(i * 9 + t), 315 + 8 * i, 160, 17, S ? '#fff0fa39' : '#ffdb8440');
      }
      c.drawImage(front, 0, 0, 960, 540);
      rect(0, 0, 960, 105, sky(0, 105, '#100a25ef', '#110b2944', '#100c2500'));
      rect(0, 435, 960, 105, sky(435, 540, '#080a2200', '#08081aaf'));
      if (A)
        for (let [x, Y, s] of [
          [175, 450, 1.12],
          [248, 448, 0.72],
          [786, 448, 1.05],
          [718, 432, 0.63],
        ]) {
          let a = Y - 123 * s;
          glow(x, a, 73 * s, 80 * s, '#ff821a80');
          glow(x, a, 24 * s + 3 * sin(t * 4 + x), 32 * s, '#fff578cf');
        }
      if (!U)
        for (let i = 0; i < 90; i++) {
          let a = R() * T,
            f = (u + R()) % 1,
            z = R(),
            x = R() * 1120 - 155 + f * 162 + 42 * sin(a + T * f),
            Y = f * 586 - 18 + 10 * cos(t * 3 + a);
          c.globalAlpha = Math.min(1, f * 15, (1 - f) * 15) * (0.48 + z * 0.52);
          local(x, Y, 2 + 6 * z, t * 2 + a + 0.62 * sin(t * 3 + a), () => {
            c.scale(0.18 + 0.82 * abs(cos(t * 2 + a)), 1);
            if (S) oval(0, 0, 0.64, 1.05, i % 2 ? '#fff0ec' : '#ffb3cf');
            else leaf(0, 0, 1.55, ['#ff9221', '#ffcd39', '#ec4810'][i % 3], 0);
          });
        }
      c.globalAlpha = 1;
      for (let i = 0; i < 48; i++) {
        let x = R() * 960,
          Y = 380 + R() * 108,
          a = R() * T,
          b = 0.5 + 0.5 * sin(t * 2 + a);
        x += 13 * sin(a + t);
        Y += 11 * cos(t * 2 + a);
        c.globalAlpha = b;
        glow(x, Y, 7, 7, U ? '#ff9b5c' : '#ffdb65');
        oval(x, Y, 1.5, 1.5, '#ffffba');
      }
      c.globalAlpha = 1;
      glow(480, 355, 250, 74, '#1f0c31ac');
    };
  }
  const root = document.documentElement,
    body = document.body;
  const reduced = matchMedia('(prefers-reduced-motion: reduce)');
  let draw,
    canvas,
    current,
    frame,
    last,
    delay,
    elapsed = 0;
  function motion() {
    return !reduced.matches && !root.hasAttribute('data-still');
  }
  function clear() {
    if (canvas) canvas.remove();
    draw = canvas = current = null;
    if (body.classList.contains('landscape')) body.classList.remove('landscape');
  }
  function tick(now) {
    if (now - last >= delay) {
      const before = performance.now();
      elapsed += now - last;
      draw((elapsed % 12000) / 12000);
      last = now;
      // Allow slow displays to spend most of each frame on game controls and media.
      delay = Math.min(250, Math.max(48, (performance.now() - before) * 4));
    }
    frame = requestAnimationFrame(tick);
  }
  function sync() {
    cancelAnimationFrame(frame);
    const name = root.dataset.season;
    // The pult shows the scene between games only.
    if (!name || body.classList.contains('in-game')) {
      if (canvas) clear();
      return;
    }
    if (
      document.hidden ||
      body.classList.contains('blank') ||
      document.querySelector('.has-video, #screen video:not([hidden]), #scene video')
    )
      return;
    if (name !== current) {
      clear();
      canvas = cv();
      canvas.id = 'scenery';
      canvas.setAttribute('aria-hidden', 'true');
      const ctx = pen(canvas, { alpha: false, willReadFrequently: !pult });
      if (!ctx) {
        clear();
        return;
      }
      draw = name === 'snow' ? winter(ctx) : landscape(ctx, name);
      current = name;
      elapsed = 0;
      draw(0);
      if (pult) draw = null;
      body.prepend(canvas);
      body.classList.add('landscape');
    }
    last = performance.now();
    delay = 48;
    if (!pult && motion()) frame = requestAnimationFrame(tick);
  }
  const observer = new MutationObserver(sync);
  observer.observe(root, { attributes: true, attributeFilter: ['data-season', 'data-still'] });
  observer.observe(body, { attributes: true, attributeFilter: ['class', 'data-view'] });
  observer.observe(document.getElementById('screen') || document.getElementById('scene') || body, { childList: true });
  document.addEventListener('visibilitychange', sync);
  document.addEventListener('play', sync, true);
  document.addEventListener('ended', sync, true);
  if (reduced.addEventListener) reduced.addEventListener('change', sync);
  window.addEventListener('pageshow', sync);
  window.addEventListener('pagehide', () => cancelAnimationFrame(frame));
  sync();
})();
