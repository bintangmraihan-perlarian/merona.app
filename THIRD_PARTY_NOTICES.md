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

## Models not offered

ZITS, MAT, Stable Diffusion inpainting, and Flux Fill are not downloaded or bundled. Their
licences and hardware requirements are outside what this app can run on a phone.
