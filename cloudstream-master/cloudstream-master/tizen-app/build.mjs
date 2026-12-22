import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import * as esbuild from "esbuild";
import * as babel from "@babel/core";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = __dirname;
const distDir = path.join(rootDir, "dist");

function cleanDir(dir) {
  if (fs.existsSync(dir)) {
    fs.rmSync(dir, { recursive: true, force: true });
  }
  fs.mkdirSync(dir, { recursive: true });
}

function assertM69JsCompatibility(code) {
  // Check for ES2020+ syntax outside of string literals/comments using a conservative AST/regex check.
  // First strip single-line/multi-line comments and quoted strings for quick syntactic checks,
  // or parse with Babel parser at ecmaVersion 2018.
  const forbiddenPatterns = [
    { name: "optional chaining (?.)", regex: /\?\./ },
    { name: "nullish coalescing (??)", regex: /\?\?/ }
  ];
  // Parse with babel at ES2018? Actually @babel/preset-env chrome: 69 transforms ?., ??, #priv, etc.
  // We verify via Babel parser with only es2018 plugins (no optionalChaining/nullishCoalescing/classPrivateProperties)
  // Wait: @babel/core's parseSync enables modern syntax by default; instead verify with regex on stripped strings + acorn/esbuild target check.
  const stripped = code
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .replace(/\/\/[^\n]*/g, "")
    .replace(/"(?:\\.|[^"\\])*"/g, '""')
    .replace(/'(?:\\.|[^'\\])*'/g, "''")
    .replace(/`(?:\\.|[^`\\])*`/g, "``");

  for (const pat of forbiddenPatterns) {
    if (pat.regex.test(stripped)) {
      throw new Error(`Chromium M69 check failed: found ${pat.name} in dist/app.js`);
    }
  }
  // Parse as a classic <script> so top-level await or ESM import/export fails cleanly,
  // while valid `await` inside `async` functions (Chrome 55+) is permitted.
  babel.parseSync(code, {
    filename: "app.js",
    babelrc: false,
    configFile: false,
    sourceType: "script"
  });
}

function assertM69CssCompatibility(css) {
  if (/\binset\s*:/.test(css)) {
    throw new Error("Chromium M69 CSS check failed: found 'inset:' in styles.css");
  }
  if (/\baspect-ratio\s*:/.test(css)) {
    throw new Error("Chromium M69 CSS check failed: found 'aspect-ratio:' in styles.css");
  }
  // Check for display: flex paired with gap:/row-gap:/column-gap: inside the same rule block
  const blocks = css.split("}");
  for (const block of blocks) {
    if (/display\s*:\s*(?:inline-)?flex\b/.test(block)) {
      if (/\bgap\s*:/.test(block)) {
        throw new Error("Chromium M69 CSS check failed: found 'display: flex' + 'gap:' in the same rule");
      }
      if (/\brow-gap\s*:/.test(block)) {
        throw new Error("Chromium M69 CSS check failed: found 'display: flex' + 'row-gap:' in the same rule");
      }
      if (/\bcolumn-gap\s*:/.test(block)) {
        throw new Error("Chromium M69 CSS check failed: found 'display: flex' + 'column-gap:' in the same rule");
      }
    }
  }
}

async function build() {
  cleanDir(distDir);

  const entryFile = path.join(rootDir, "src", "main.tsx");
  const bundled = await esbuild.build({
    entryPoints: [entryFile],
    bundle: true,
    write: false,
    format: "iife",
    target: ["es2018"],
    jsxFactory: "h",
    jsxFragment: "Fragment",
    sourcemap: false,
    minify: false,
    define: {
      "process.env.NODE_ENV": '"production"'
    }
  });

  const bundledCode = bundled.outputFiles[0].text;

  // Transpile the full IIFE bundle (including Preact) down to Chromium 69
  const transpiled = babel.transformSync(bundledCode, {
    filename: "app.js",
    babelrc: false,
    configFile: false,
    compact: false,
    presets: [
      [
        "@babel/preset-env",
        {
          targets: { chrome: "69" },
          modules: false
        }
      ]
    ]
  });

  if (!transpiled || !transpiled.code) {
    throw new Error("Babel transpilation produced empty output");
  }

  assertM69JsCompatibility(transpiled.code);

  fs.writeFileSync(path.join(distDir, "app.js"), transpiled.code, "utf8");

  const staticAssets = ["index.html", "styles.css", "config.xml", "icon.png"];
  for (const asset of staticAssets) {
    const srcPath = path.join(rootDir, asset);
    if (!fs.existsSync(srcPath)) {
      throw new Error(`Missing required asset: ${srcPath}`);
    }
    if (asset === "styles.css") {
      const css = fs.readFileSync(srcPath, "utf8");
      assertM69CssCompatibility(css);
    }
    fs.copyFileSync(srcPath, path.join(distDir, asset));
  }

  console.log("Built tizen-app/dist/ successfully for Chromium M69.");
}

build().catch((err) => {
  console.error(err);
  process.exit(1);
});
