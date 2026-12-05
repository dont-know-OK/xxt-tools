// 生成 App 图标：暖色便签 + 一条红色截止条。零依赖，手写 PNG 编码。
import fs from 'node:fs';
import zlib from 'node:zlib';

const SIZE = 192;
const SS = 4;                 // 超采样倍数
const W = SIZE * SS;

function crc32(buf) {
  let c, table = [];
  for (let n = 0; n < 256; n++) {
    c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c >>> 0;
  }
  let crc = 0xffffffff;
  for (let i = 0; i < buf.length; i++) crc = table[(crc ^ buf[i]) & 0xff] ^ (crc >>> 8);
  return (crc ^ 0xffffffff) >>> 0;
}

function chunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length);
  const t = Buffer.from(type, 'ascii');
  const body = Buffer.concat([t, data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(body));
  return Buffer.concat([len, body, crc]);
}

// 画布：RGBA
const px = new Uint8Array(W * W * 4);

function put(x, y, r, g, b, a) {
  if (x < 0 || y < 0 || x >= W || y >= W) return;
  const i = (y * W + x) * 4;
  if (a >= 255) {
    px[i] = r; px[i + 1] = g; px[i + 2] = b; px[i + 3] = 255;
    return;
  }
  // 简单 alpha 混合
  const sa = a / 255, da = px[i + 3] / 255;
  const outA = sa + da * (1 - sa);
  if (outA <= 0) return;
  px[i] = Math.round((r * sa + px[i] * da * (1 - sa)) / outA);
  px[i + 1] = Math.round((g * sa + px[i + 1] * da * (1 - sa)) / outA);
  px[i + 2] = Math.round((b * sa + px[i + 2] * da * (1 - sa)) / outA);
  px[i + 3] = Math.round(outA * 255);
}

function roundRect(x0, y0, x1, y1, rad, r, g, b) {
  for (let y = Math.floor(y0); y <= Math.ceil(y1); y++) {
    for (let x = Math.floor(x0); x <= Math.ceil(x1); x++) {
      const cx = Math.min(Math.max(x, x0 + rad), x1 - rad);
      const cy = Math.min(Math.max(y, y0 + rad), y1 - rad);
      const dx = x - cx, dy = y - cy;
      if (dx * dx + dy * dy <= rad * rad) put(x, y, r, g, b, 255);
    }
  }
}

const s = (v) => Math.round(v * W);

// 底板
roundRect(s(0.045), s(0.045), s(0.955), s(0.955), s(0.20), 0xff, 0xfb, 0xf2);
// 描边（画一层稍大的底色再盖一层，得到 2.5% 的边）
roundRect(s(0.045), s(0.045), s(0.955), s(0.955), s(0.20), 0xe8, 0xdf, 0xc6);
roundRect(s(0.067), s(0.067), s(0.933), s(0.933), s(0.185), 0xff, 0xfb, 0xf2);

// 红色截止条
roundRect(s(0.20), s(0.20), s(0.80), s(0.295), s(0.048), 0xc0, 0x39, 0x2b);
// 三条灰线
roundRect(s(0.20), s(0.39), s(0.80), s(0.465), s(0.038), 0xc3, 0xb8, 0x99);
roundRect(s(0.20), s(0.545), s(0.80), s(0.62), s(0.038), 0xd2, 0xc9, 0xae);
roundRect(s(0.20), s(0.70), s(0.56), s(0.775), s(0.038), 0xd2, 0xc9, 0xae);

// 超采样降采样
const out = Buffer.alloc(SIZE * SIZE * 4);
for (let y = 0; y < SIZE; y++) {
  for (let x = 0; x < SIZE; x++) {
    let r = 0, g = 0, b = 0, a = 0;
    for (let sy = 0; sy < SS; sy++) {
      for (let sx = 0; sx < SS; sx++) {
        const i = ((y * SS + sy) * W + (x * SS + sx)) * 4;
        const sa = px[i + 3] / 255;
        r += px[i] * sa; g += px[i + 1] * sa; b += px[i + 2] * sa; a += px[i + 3];
      }
    }
    const n = SS * SS;
    const o = (y * SIZE + x) * 4;
    const aa = a / n;
    if (aa <= 0) { out[o] = 0; out[o + 1] = 0; out[o + 2] = 0; out[o + 3] = 0; continue; }
    const wsum = a / 255;
    out[o] = Math.round(r / wsum);
    out[o + 1] = Math.round(g / wsum);
    out[o + 2] = Math.round(b / wsum);
    out[o + 3] = Math.round(aa);
  }
}

// 编码 PNG
const raw = Buffer.alloc((SIZE * 4 + 1) * SIZE);
for (let y = 0; y < SIZE; y++) {
  raw[y * (SIZE * 4 + 1)] = 0;
  out.copy(raw, y * (SIZE * 4 + 1) + 1, y * SIZE * 4, (y + 1) * SIZE * 4);
}
const ihdr = Buffer.alloc(13);
ihdr.writeUInt32BE(SIZE, 0);
ihdr.writeUInt32BE(SIZE, 4);
ihdr[8] = 8;
ihdr[9] = 6;   // RGBA
const png = Buffer.concat([
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
  chunk('IHDR', ihdr),
  chunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
  chunk('IEND', Buffer.alloc(0)),
]);
fs.writeFileSync('app/res/drawable/icon.png', png);
console.log('icon.png ' + png.length + ' bytes, ' + SIZE + 'x' + SIZE);
