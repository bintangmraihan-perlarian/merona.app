# Object removal

Object removal runs entirely on the phone. The app ships no weights. The user downloads a model
in Settings, picks it as the default, then paints over an object in the editor.

## Models

| model | download | RAM | speed | best for | license |
|---|---:|---:|---|---|---|
| MI-GAN | 28 MB | 4 GB+ | 1 to 3 s | Small objects, streets, landscapes | MIT |
| LaMa | 103 MB | 4 GB+ | 4 to 15 s | Large objects, busy backgrounds | Apache-2.0 |
| LaMa Compact | 37 MB | 4 GB+ | 5 to 20 s | Large objects, low storage | Apache-2.0 |

The memory figures are total device RAM, not free RAM. The first run is slower because ONNX
Runtime loads the graph. Both LaMa exports are heavier than MI-GAN; LaMa Compact trades a little
quality for a 37 MB download, and the full LaMa export is the safer choice for very heavy
backgrounds. If a model runs out of memory, the app reports that instead of crashing.

Sources:

- MI-GAN: `CardAnvilModels/MI-GAN-ONNX` on Hugging Face, an ONNX pipeline export of the Picsart
  MI-GAN model.
- LaMa: `AUXOUT-TEAM/agit-lama-inpainting` on Hugging Face, a dynamic export of big-lama with
  fp16-stored weights cast to fp32 at load.
- LaMa Compact: `othytenk/lama-int4-int8` on Hugging Face, a weight-quantized LaMa export with
  4-bit and 8-bit storage.

The older 208 MB fixed-size LaMa export was replaced in 0.9.2; leftover model files are removed on
first launch. AOT-GAN stays removed because its CelebAHQ checkpoint is face-only and produced
unusable fills on general photos.

Each download is pinned to a file and a SHA-256 digest. The model manager verifies the digest
before installing. A damaged download is deleted and can be retried.

## Downloads

Downloads go through Android's `DownloadManager`, so they continue if the user leaves the screen.
The default is Wi-Fi only; the switch is in the model manager. Weights are stored in the app's
external files directory:

```
Android/data/app.merona.photo/files/models/<model-id>/
```

Deleting a model removes its directory. It does not touch the photos or the edit sidecars.

## Flow

1. Open a photo, tap AI, then Object remover.
2. If no model is installed, the editor offers to open Settings.
3. Paint over the object with one finger. Brush size ranges from 2 to 16 percent of the short
   side. While the brush slider moves, a ring on the photo shows the projected size and the label
   shows the source-pixel diameter. Two fingers pinch to zoom up to 6x and drag to move the photo;
   one finger still paints at the current zoom. Undo stroke and Clear are available before
   running.
4. Tap Remove. The editor crops around the mask, runs the model once at 512x512, and shows the
   result over the full frame at normal zoom.
5. Keep commits the result. Run again repeats the same model and may return the same fill.
   Cancel returns to the mask.

The undo button cancels a removal candidate, reverts accepted removals, and also reverts persisted
removals when a photo is reopened in the session. A removal is one history entry. Redo restores
it.

## Persistence and export

Accepted removals are stored as PNG patches plus a JSON index in `filesDir/retouch/<photo>/`.
They are applied to the working image on open, so the user sees the same result after a restart.

Exports decode the original at the chosen size, scale each stored rectangle to that size, blend
the patch, then run the colour pipeline and crop. The rest of the photo keeps full resolution. The
patch itself is limited by what a 512x512 model can generate, so very large removed areas will look
softer than the surrounding photo.

## Limitations

- One 512x512 tile per removal. Selections larger than roughly 400 px at working resolution lose
  detail. Split a very large object into several removals if the edge looks soft.
- The models are deterministic. Run again is not a new random sample.
- Masks are not saved after Keep. Only the accepted patch is stored.
- ZITS, MAT, Stable Diffusion inpainting, and Flux Fill are not offered. They need desktop-class
  GPUs and multi-gigabyte weights, so they cannot run on a phone in a reasonable time or memory
  budget. Face-only, manga-only, and low-quality quantized ONNX exports were also evaluated and
  rejected.
