# whatcode-plugin-sdk

TypeScript definitions and a starter template for [WhatCode](https://github.com/theforgottenmanofwild/WhatCode) plugins (API version 1).

```sh
npm install --save-dev whatcode-plugin-sdk
```

Add this line at the top of your plugin's script to get completion and checking:

```js
/// <reference types="whatcode-plugin-sdk" />
```

Plugins run without a DOM or Node, so set `"lib": ["ES2020"]` in `jsconfig.json` or `tsconfig.json`.

The files to start a plugin from are in `node_modules/whatcode-plugin-sdk/template/`.

## License

The files in this folder are under the MIT license (see `LICENSE`).
