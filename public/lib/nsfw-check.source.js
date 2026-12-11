import * as tf from "@tensorflow/tfjs";
import { load } from "nsfwjs/core";
import { MobileNetV2Model } from "nsfwjs/models/mobilenet_v2";
// Only the small MobileNetV2 model (about 3.5 MB) is bundled.
let modelPromise = null;
window.clipupPhotoCheck = async function (img) {
  if (!modelPromise) modelPromise = load("MobileNetV2", { modelDefinitions: [MobileNetV2Model] });
  const model = await modelPromise;
  return model.classify(img);
};
window.clipupTf = tf;
