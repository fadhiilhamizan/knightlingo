"""Packs the source code Mozilla asks for when the Firefox add-on is uploaded to AMO.

Writes extension/web-ext-artifacts/knightlingo-source-<version>.zip with only what the build reads
(no node_modules, builds, tests or local files) and README-BUILD.md at its root.
Run from anywhere: python extension/scripts/package_source.py  (or: npm run package:source)
"""
import json
import os
import zipfile

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
INCLUDE = [
    'extension/src', 'extension/static', 'extension/build.mjs', 'extension/package.json',
    'extension/package-lock.json', 'extension/README.md',
    'app/src/main/assets/pieces.bin', 'branding/logo.svg',
]

README = """# Knightlingo {version}: building the Firefox add-on from source

The add-on is built from this source with one script, `extension/build.mjs` (run by
`npm run build`). The JavaScript in the add-on is bundled by esbuild from `extension/src`, without
minification. No other code generation, transpilation or obfuscation is involved.

## Build environment

- Operating system: Windows 11 (64-bit) was used. The build is plain Node.js and also runs on
  macOS and Linux; nothing in it is specific to one system.
- Node.js **24.15.0** with npm **11.12.1** (the npm that comes with it).
- Internet access for `npm ci`, which downloads the exact dependency versions pinned in
  `extension/package-lock.json`:
  - esbuild 0.28.2 (bundler)
  - chess.js 1.4.0 (chess rules, bundled into the add-on)
  - stockfish 19.0.1 (chess engine; its `.js` and `.wasm` files are copied unmodified)
  - @resvg/resvg-js 2.6.2 (renders the toolbar icons from `branding/logo.svg`)

## Installing Node.js and npm

Download Node.js 24.15.0 from https://nodejs.org/dist/v24.15.0/ (Windows: the `.msi`
installer; macOS: the `.pkg`; Linux: the `.tar.xz` archive) and install it with the default
options; npm 11.12.1 is included. Or with a version manager: `nvm install 24.15.0` then
`nvm use 24.15.0`. Check with:

    node -v    # v24.15.0
    npm -v     # 11.12.1

## Step-by-step build

1. Unzip this archive. Keep its folder layout: the build reads `app/src/main/assets/pieces.bin`
   and `branding/logo.svg` next to the `extension` folder.
2. Open a terminal in the `extension` folder.
3. Install the pinned dependencies:

       npm ci

4. Build:

       npm run build

5. The Firefox add-on is now in `extension/dist-firefox/` (the same run also writes the Chrome
   build to `extension/dist/`, which is not part of this submission). Its files match the
   uploaded package:
   - `content.js`, `background.js`: esbuild bundles of `extension/src/content.js` and
     `extension/src/background-firefox.js`
   - `manifest.json`: generated from `extension/static/manifest.json` by `build.mjs`
   - `stockfish/`: copied unmodified from `node_modules/stockfish/bin/`
   - `icons/`: rendered from `branding/logo.svg`

The uploaded package itself is that folder zipped by Mozilla's web-ext tool
(`npm run package:firefox`, which runs `npx web-ext@10 build -s dist-firefox`).
"""


def main():
    version = json.load(open(os.path.join(ROOT, 'extension/static/manifest.json'), encoding='utf-8'))['version']
    out_dir = os.path.join(ROOT, 'extension/web-ext-artifacts')
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, f'knightlingo-source-{version}.zip')
    files = []
    for path in INCLUDE:
        full = os.path.join(ROOT, path)
        if os.path.isdir(full):
            for folder, _, names in os.walk(full):
                files += [os.path.join(folder, name) for name in names]
        else:
            files.append(full)
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as archive:
        archive.writestr('README-BUILD.md', README.format(version=version))
        for path in sorted(files):
            archive.write(path, os.path.relpath(path, ROOT).replace(os.sep, '/'))
    print(f'{out}: {len(files) + 1} files, {os.path.getsize(out)} bytes')


if __name__ == '__main__':
    main()
