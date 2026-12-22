import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import * as esbuild from "esbuild";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, "..");
const outDir = path.join(rootDir, ".tmp-tests");

async function runTests() {
  if (fs.existsSync(outDir)) {
    fs.rmSync(outDir, { recursive: true, force: true });
  }
  fs.mkdirSync(outDir, { recursive: true });

  try {
    const testEntries = fs
      .readdirSync(__dirname)
      .filter((name) => name.endsWith(".test.ts"))
      .map((name) => path.join(__dirname, name));

    await esbuild.build({
      entryPoints: testEntries,
      outdir: outDir,
      bundle: true,
      platform: "node",
      format: "esm",
      target: ["node20"],
      outExtension: { ".js": ".mjs" }
    });

    const compiledFiles = fs
      .readdirSync(outDir)
      .filter((name) => name.endsWith(".mjs"))
      .map((name) => path.join(outDir, name));

    const result = spawnSync(process.execPath, ["--test", ...compiledFiles], {
      stdio: "inherit"
    });

    if (result.status !== 0) {
      process.exit(result.status || 1);
    }
  } finally {
    if (fs.existsSync(outDir)) {
      fs.rmSync(outDir, { recursive: true, force: true });
    }
  }
}

runTests().catch((err) => {
  console.error(err);
  process.exit(1);
});
