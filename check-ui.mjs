// 只做语法检查：把 ui.html 里的脚本抽出来，用 new Function 解析（不执行）
import fs from 'node:fs';

const html = fs.readFileSync('app/assets/ui.html', 'utf8');
const blocks = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)];
if (blocks.length !== 1) {
  console.error('期望恰好 1 个 <script>，实际 ' + blocks.length);
  process.exit(1);
}
const code = blocks[0][1];
try {
  new Function(code);
  console.log('JS OK · ' + code.length + ' 字符');
} catch (e) {
  console.error('JS 语法错误: ' + e.message);
  process.exit(1);
}
