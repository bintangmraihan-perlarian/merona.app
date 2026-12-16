# Third-party notices

Merona bundles ONNX Runtime and downloads model weights when the user asks for them. The model
weights are not part of this repository or the APK.

## ONNX Runtime

- Project: https://github.com/microsoft/onnxruntime
- License: MIT
- Use: on-device inference for object removal.

MIT License

Copyright (c) Microsoft Corporation

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
associated documentation files (the "Software"), to deal in the Software without restriction,
including without limitation the rights to use, copy, modify, merge, publish, distribute,
sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or
substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT
OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

## MI-GAN

- Model: MI-GAN, Picsart AI Research (PAIR), ICCV 2023.
- Source: https://github.com/Picsart-AI-Research/MI-GAN
- ONNX export: https://huggingface.co/CardAnvilModels/MI-GAN-ONNX
- License: MIT

## LaMa

- Model: Resolution-robust Large Mask Inpainting with Fourier Convolutions, Samsung AI.
- Source: https://github.com/advimman/lama
- ONNX export: https://huggingface.co/AUXOUT-TEAM/agit-lama-inpainting
- License: Apache-2.0

## LaMa Compact

- Model: weight-quantized LaMa (4-bit and 8-bit weights), derived from the same upstream model.
- Source: https://github.com/advimman/lama
- ONNX export: https://huggingface.co/othytenk/lama-int4-int8
- License: Apache-2.0

## MODNet

- Model: MODNet portrait matting, ZHKKKe.
- Source: https://github.com/ZHKKKe/MODNet
- ONNX export: https://huggingface.co/Xenova/modnet
- License: Apache-2.0

## Depth Anything V2 Small

- Model: Depth Anything V2 Small, relative depth estimation.
- Source: https://github.com/DepthAnything/Depth-Anything-V2
- ONNX export: https://huggingface.co/onnx-community/depth-anything-v2-small
- License: Apache-2.0 (Small model; Base and larger models are non-commercial).

## U2Netp

- Model: U-2-Netp lightweight salient-object segmentation.
- Source: https://github.com/xuebinqin/U-2-Net
- ONNX export: https://huggingface.co/BritishWerewolf/U-2-Netp
- License: Apache-2.0

## Real-ESRGAN General x4v3

- Model: Real-ESRGAN General x4v3 super-resolution variants.
- Source: https://github.com/xinntao/Real-ESRGAN
- ONNX export: https://huggingface.co/openpixels-app/browser-models
- License: BSD-3-Clause

## Retinexformer (ONNX sample)

- Model: Retinexformer low-light enhancement.
- Source: https://github.com/caiyuanhao1998/Retinexformer
- ONNX sample: https://github.com/Kazuhito00/Retinexformer-ONNX-Sample
- License: MIT (code); review upstream checkpoint and dataset notices.

## SkyWater SegFormer B2

- Model: SkyWater sky segmentation, MiT-B2.
- Source: https://github.com/Vincentqyw/skywater_seg
- ONNX export: https://huggingface.co/Realcat/skywater_seg
- License: MIT; confirm the upstream license notice before redistribution.

## Merona Skies (Poly Haven HDRIs)

- Files: five 2K pure-sky Radiance HDR plates (Clear Day, Golden Hour, Dusk, Storm, Night).
- Source: https://polyhaven.com/hdris/skies
- License: CC0 1.0 Universal, https://polyhaven.com/license
- Captures: Kloofendal 48d Partly Cloudy, Qwantani Sunset, Qwantani Dusk 2, Kloofendal Overcast,
  Qwantani Night. Downloaded on demand through Merona Skies and tone mapped on device.

## SlimSAM (Tap Select)

- Model: SlimSAM 77-uniform, quantized ONNX vision encoder and prompt decoder.
- Source: https://huggingface.co/Xenova/slimsam-77-uniform
- License: Apache-2.0.

## Real-ESRGAN x2plus ONNX

- Model: Real-ESRGAN x2plus, native 2x super-resolution.
- ONNX export: https://huggingface.co/swyrocks/unfade-realesrgan-x2plus-onnx
- License: BSD-3-Clause.

## Models not offered

ZITS, MAT, Stable Diffusion inpainting, and Flux Fill are not downloaded or bundled. Their
licences and hardware requirements are outside what this app can run on a phone.
