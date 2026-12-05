// 无 Gradle 构建：直接调用现有 android/tools 里的 JDK17 + build-tools34 + platform34
// 用法：node build.mjs  →  out/学习通便签.apk
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';

const ROOT = process.cwd();
const TOOLS = process.env.XXT_TOOLS
  ? path.resolve(process.env.XXT_TOOLS)
  : path.resolve(ROOT, '..', 'android', 'tools');
const JDK = path.join(TOOLS, 'jdk', 'jdk-17.0.2');
const BT = path.join(TOOLS, 'build-tools', 'android-14');
const ANDROID_JAR = path.join(TOOLS, 'platform', 'android-34', 'android.jar');

const BUILD = path.join(ROOT, 'build');
const OUT = path.join(ROOT, 'out');
const KS = path.join(ROOT, 'xxt.keystore');
const KS_PASS = 'xxtnote';
const KS_ALIAS = 'xxt';

for (const p of [JDK, BT, ANDROID_JAR]) {
  if (!fs.existsSync(p)) {
    console.error('缺少构建工具: ' + p);
    process.exit(1);
  }
}

const env = {
  ...process.env,
  JAVA_HOME: JDK,
  PATH: path.join(JDK, 'bin') + ';' + BT + ';' + process.env.PATH,
};

function log(m) { console.log('\n=== ' + m + ' ==='); }

function run(cmd, args) {
  const r = spawnSync(cmd, args, { stdio: 'inherit', env, cwd: ROOT });
  if (r.status !== 0) throw new Error(cmd + ' 失败，退出码 ' + r.status);
}

function runBat(bat, args) {
  const r = spawnSync(process.env.ComSpec || 'cmd.exe', ['/c', bat, ...args],
    { stdio: 'inherit', env, cwd: ROOT });
  if (r.status !== 0) throw new Error(path.basename(bat) + ' 失败，退出码 ' + r.status);
}

function walk(dir, out = []) {
  if (!fs.existsSync(dir)) return out;
  for (const name of fs.readdirSync(dir)) {
    const p = path.join(dir, name);
    if (fs.statSync(p).isDirectory()) walk(p, out);
    else out.push(p);
  }
  return out;
}

fs.rmSync(BUILD, { recursive: true, force: true });
for (const d of ['gen', 'classes', 'dex']) fs.mkdirSync(path.join(BUILD, d), { recursive: true });
fs.mkdirSync(OUT, { recursive: true });

log('1/7 编译资源');
run(path.join(BT, 'aapt2.exe'), ['compile', '--dir', 'app/res', '-o', 'build/res.zip']);

log('2/7 链接 APK 骨架');
run(path.join(BT, 'aapt2.exe'), [
  'link',
  '-o', 'build/base.apk',
  '-I', ANDROID_JAR,
  '--manifest', 'app/AndroidManifest.xml',
  '-R', 'build/res.zip',
  '--java', 'build/gen',
  '--min-sdk-version', '24',
  '--target-sdk-version', '34',
  '--auto-add-overlay',
  '-A', 'app/assets',
]);

log('3/7 编译 Java');
const javaFiles = walk(path.join(ROOT, 'app', 'src')).filter((f) => f.endsWith('.java'));
const rJava = walk(path.join(BUILD, 'gen')).filter((f) => f.endsWith('R.java'));
console.log('  java 源文件 ' + javaFiles.length + ' 个');
run(path.join(JDK, 'bin', 'javac.exe'), [
  '-encoding', 'UTF-8',
  '-source', '8', '-target', '8',
  '-nowarn',
  '-bootclasspath', ANDROID_JAR,
  '-d', 'build/classes',
  ...rJava,
  ...javaFiles,
]);

log('4/7 dex');
const classes = walk(path.join(BUILD, 'classes')).filter((f) => f.endsWith('.class'));
runBat(path.join(BT, 'd8.bat'), [
  '--lib', ANDROID_JAR,
  '--min-api', '24',
  '--release',
  '--output', 'build/dex',
  ...classes,
]);

log('5/7 写入 classes.dex');
run(path.join(JDK, 'bin', 'jar.exe'),
  ['uf', 'build/base.apk', '-C', 'build/dex', 'classes.dex']);

log('6/7 对齐 + 签名');
const aligned = path.join(BUILD, 'aligned.apk');
run(path.join(BT, 'zipalign.exe'), ['-f', '4', 'build/base.apk', aligned]);

if (!fs.existsSync(KS)) {
  run(path.join(JDK, 'bin', 'keytool.exe'), [
    '-genkeypair', '-keystore', KS, '-alias', KS_ALIAS,
    '-storepass', KS_PASS, '-keypass', KS_PASS,
    '-dname', 'CN=XXT Note, O=Personal, C=CN',
    '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10950',
  ]);
}

const unsigned = path.join(BUILD, 'unsigned.apk');
fs.copyFileSync(aligned, unsigned);
const signedTmp = path.join(OUT, 'xxtnote.apk');
runBat(path.join(BT, 'apksigner.bat'), [
  'sign',
  '--ks', KS,
  '--ks-pass', 'pass:' + KS_PASS,
  '--key-pass', 'pass:' + KS_PASS,
  '--out', signedTmp,
  unsigned,
]);

const finalApk = path.join(OUT, '学习通便签.apk');
if (fs.existsSync(finalApk)) fs.rmSync(finalApk, { force: true });
fs.renameSync(signedTmp, finalApk);

log('7/7 校验签名');
runBat(path.join(BT, 'apksigner.bat'), ['verify', '--print-certs', finalApk]);

console.log('\nAPK: ' + finalApk + '  ' + (fs.statSync(finalApk).size / 1024).toFixed(0) + ' KB');
