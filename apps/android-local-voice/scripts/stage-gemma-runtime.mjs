import { createHash } from "node:crypto";
import { createReadStream } from "node:fs";
import { lstat, mkdir, mkdtemp, readFile, rename, rm, stat, writeFile } from "node:fs/promises";
import { basename, dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { spawnSync } from "node:child_process";

const sha = "f5f358eb84d00b84c31220e23370790cbe13d945a620cda168a1b8c348f2950f";
const root = "llama-b13435";
const launcher = "libdock_llama_server_exec.so";
const supervisor = "libdock_gemma_supervisor.so";
const libs = [
  "libllama-server-impl.so", "libllama-common.so", "libmtmd.so", "libllama.so",
  "libggml.so", "libggml-base.so", "libggml-cpu.so", "libggml-rpc.so",
  "libggml-hexagon.so", "libggml-opencl.so",
];
const platform = ["libm.so", "libdl.so", "libc.so", "liblog.so", "libOpenCL.so"];
const neededBy = {
  [launcher]: ["libllama-server-impl.so", "libllama-common.so", "libmtmd.so", "libllama.so", "libggml.so", "libggml-cpu.so", "libggml-rpc.so", "libggml-opencl.so", "libggml-hexagon.so", "libggml-base.so"],
  "libggml-opencl.so": ["libOpenCL.so", "libggml-base.so"],
};
const members = new Map([
  [`${root}/LICENSE`, "assets/NOTICE-llama-cpp.txt"],
  [`${root}/bin/llama-server`, `jniLibs/arm64-v8a/${launcher}`],
  ...libs.map(n => [`${root}/lib/${n}`, `jniLibs/arm64-v8a/${n}`]),
]);
function require(check, error) {
  if (!check) throw new Error(error);
}
function verifyElf(bytes, name) {
  const wantExe = name === launcher || name === supervisor;
  const u16 = o => bytes.readUInt16LE(o);
  const u32 = o => bytes.readUInt32LE(o);
  const u64 = o => Number(bytes.readBigUInt64LE(o));
  const string = (o, max) => {
    const end = bytes.indexOf(0, o);
    require(o >= 0 && end >= o && end < max, `${name}: unterminated ELF string`);
    return bytes.toString("ascii", o, end);
  };
  require(bytes.length >= 64 && u32(0) === 0x464c457f && bytes[4] === 2 && bytes[5] === 1 &&
    u16(16) === 3 && u16(18) === 183, `${name}: expected ELF64 AArch64 ET_DYN`);
  const off = u64(32), ent = u16(54), num = u16(56);
  require(ent === 56 && off + ent * num <= bytes.length, `${name}: invalid segment table`);
  const ph = Array.from({length: num}, (_, i) => {
    const p = off + ent * i, o = u64(p + 8), fs = u64(p + 32);
    require(Number.isSafeInteger(o) && Number.isSafeInteger(fs) && o + fs <= bytes.length, `${name}: invalid segment`);
    return {type: u32(p), o, fs, va: u64(p + 16), align: u64(p + 48)};
  });
  const loads = ph.filter(p => p.type === 1);
  require(loads.length && loads.every(p => p.align >= 0x4000 && p.o % 0x4000 === p.va % 0x4000),
    `${name}: not 16 KiB LOAD-aligned`);
  const interp = ph.find(p => p.type === 3);
  require(wantExe ? interp && string(interp.o, interp.o + interp.fs) === "/system/bin/linker64" : !interp,
    `${name}: unexpected Android interpreter`);
  const dyn = ph.find(p => p.type === 2);
  require(dyn && dyn.fs % 16 === 0, `${name}: invalid dynamic table`);
  const dyns = [];
  for (let p = dyn.o; p < dyn.o + dyn.fs && u64(p) !== 0; p += 16) dyns.push([u64(p), u64(p+8)]);
  const tabAddr = dyns.find(([t]) => t === 5)?.[1];
  const len = dyns.find(([t]) => t === 10)?.[1];
  const tabSeg = loads.find(p => tabAddr >= p.va && tabAddr + len <= p.va + p.fs);
  require(tabSeg, `${name}: missing dynamic string table`);
  const tab = tabSeg.o + tabAddr - tabSeg.va;
  const get = t => dyns.filter(([tag]) => tag === t).map(([, x]) => string(tab+x, tab+len));
  const deps = get(1), sonames = get(14);
  require(wantExe ? sonames.length === 0 : sonames.length === 1 && sonames[0] === name,
    `${name}: unexpected SONAME`);
  require(deps.every(n => libs.includes(n) || platform.includes(n)) &&
    (neededBy[name] ?? []).every(n => deps.includes(n)), `${name}: unexpected dependency closure`);
  require([...get(15), ...get(29)].every(s => s.split(":").every(p => p === "$ORIGIN" || p === "$ORIGIN/../lib")),
    `${name}: unexpected loader path`);
  return {name, size: bytes.length, sha256: createHash("sha256").update(bytes).digest("hex"), needed: deps};
}
async function main() {
  const verifyOnly = process.argv[3] === "--verify-only";
  require(process.argv.length === (verifyOnly ? 4 : 5),
    "Usage: node stage-gemma-runtime.mjs ARCHIVE (GENERATED_DIR ANDROID_ARM64_CLANG | --verify-only)");
  const archive = resolve(process.argv[2]), out = resolve(process.argv[3]);
  require((await stat(archive)).isFile(), "Expected one local archive file");
  if (!verifyOnly) await lstat(out).then(() => { throw new Error("Generated directory must not already exist"); }, e => {
    if (e.code !== "ENOENT") throw e;
  });
  const hash = createHash("sha256");
  for await (const b of createReadStream(archive)) hash.update(b);
  require(hash.digest("hex") === sha, "Archive digest mismatch");
  // The exact official SHA was checked before invoking tar, with an allow-list of regular members.
  const listing = spawnSync("tar", ["-tvf", archive, ...members.keys()], {encoding: "utf8", maxBuffer: 65536});
  require(listing.status === 0, "Cannot list whitelisted release members");
  const entries = listing.stdout.trim().split(/\r?\n/);
  require(entries.length === members.size && [...members.keys()].every(key =>
    entries.filter(e => e.startsWith("-") && e.endsWith(` ${key}`)).length === 1),
  "Unexpected tar member names or types");
  if (verifyOnly) {
    for (const [source, dest] of members) {
      const member = spawnSync("tar", ["-xOf", archive, source], {maxBuffer: 96 * 1024 * 1024});
      require(member.status === 0, `Cannot read member ${source}`);
      if (dest.endsWith(".so")) verifyElf(member.stdout, basename(dest));
      else require(member.stdout.toString("utf8").startsWith("MIT License"), "Unexpected release notice");
    }
    console.log(`Verified ${members.size - 1} Android arm64 executables/libraries plus MIT notice (no files written).`);
    return;
  }
  const parent = dirname(out);
  await mkdir(parent, {recursive: true});
  const tmp = await mkdtemp(join(parent, ".b13435-stage-"));
  try {
    const raw = join(tmp, "raw");
    const ready = join(tmp, "ready");
    await mkdir(raw);
    const extracted = spawnSync("tar", ["-xf", archive, "-C", raw, ...members.keys()], {encoding: "utf8"});
    require(extracted.status === 0, "Extraction failed");
    const native = join(ready, "jniLibs", "arm64-v8a");
    await mkdir(native, {recursive: true});
    await mkdir(join(ready, "assets"));
    const manifest = [];
    for (const [source, dest] of members) {
      const from = join(raw, source);
      require((await lstat(from)).isFile(), `Unexpected member ${source}`);
      const contents = await readFile(from);
      if (dest.endsWith(".so")) manifest.push(verifyElf(contents, basename(dest)));
      else require(contents.toString("utf8").startsWith("MIT License"), "Unexpected release notice");
      await rename(from, join(ready, dest));
    }
    const helper = join(native, supervisor);
    const compile = spawnSync(resolve(process.argv[4]), [
      "-O2", "-Wall", "-Wextra", "-Werror", "-fPIE", "-pie", "-Wl,-z,max-page-size=16384",
      fileURLToPath(new URL("./gemma-supervisor.c", import.meta.url)), "-o", helper,
    ], {encoding: "utf8"});
    require(compile.status === 0, compile.stderr || compile.error?.message || "Supervisor compile failed");
    manifest.push(verifyElf(await readFile(helper), supervisor));
    await writeFile(join(ready, "release.json"), JSON.stringify({tag: "b13435", sha256: sha, manifest}, null, 2) + "\n");
    await rename(ready, out);
    console.log(`Verified and staged ${manifest.length} Android arm64 executables/libraries plus MIT notice.`);
  } finally {
    // path returned by mkdtemp inside the requested parent; never delete a supplied path.
    const rel = basename(tmp);
    require(dirname(tmp) === parent && rel.startsWith(".b13435-stage-"), "Refusing unsafe staging cleanup");
    await rm(tmp, {recursive: true, force: true});
  }
}
main().catch(error => { console.error(error.message); process.exitCode = 1; });
