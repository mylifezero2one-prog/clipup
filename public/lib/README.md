# Third-party libraries

| File | Project | License |
|---|---|---|
| `nsfw-check.js` | [infinitered/nsfwjs](https://github.com/infinitered/nsfwjs) 4.4.0 with its MobileNetV2 model, plus [TensorFlow.js](https://github.com/tensorflow/tfjs) 4, bundled with esbuild from `nsfw-check.source.js` | MIT (nsfwjs), Apache-2.0 (TensorFlow.js) |
| `cropper.min.js`, `cropper.min.css` | [fengyuanchen/cropperjs](https://github.com/fengyuanchen/cropperjs) 1.7.0 | MIT |

To rebuild `nsfw-check.js`: `npm i nsfwjs@4 @tensorflow/tfjs@4 buffer esbuild`, then
`npx esbuild nsfw-check.source.js --bundle --minify --format=iife --outfile=nsfw-check.js --define:process.env.NODE_ENV='"production"' --inject:./buffer-shim.js`
(where `buffer-shim.js` is `import { Buffer } from "buffer"; export { Buffer };`).
