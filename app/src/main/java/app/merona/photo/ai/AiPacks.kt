package app.merona.photo.ai

/** One file inside a downloadable AI feature pack. */
data class AiPackFile(
    val fileName: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
)

/** A downloadable feature pack. Packs are never bundled in the APK. */
data class AiModelPack(
    val id: String,
    val name: String,
    val summary: String,
    val description: String,
    val files: List<AiPackFile>,
    val minRamGb: Int,
    val speed: String,
    val bestFor: String,
    val license: String,
    val sourceLabel: String,
    val sourceUrl: String,
) {
    val downloadBytes: Long get() = files.sumOf { it.bytes }
    val sizeLabel: String get() = formatBytes(downloadBytes)
}

object AiPackCatalog {
    const val PORTRAIT_ID = "portrait-depth"
    const val DETAIL_ID = "detail-2x"
    const val LOWLIGHT_ID = "clean-detail"
    const val SKY_ID = "sky-grade"
    const val SKIES_ID = "merona-skies"
    const val SELECT_ID = "tap-select"
    const val SELECT_ENCODER_FILE = "slimsam_vision_encoder.onnx"
    const val SELECT_DECODER_FILE = "slimsam_prompt_decoder.onnx"

    const val MODNET_FILE = "modnet.onnx"
    const val DEPTH_FILE = "depth_v2_small.onnx"
    const val U2NETP_FILE = "u2netp.onnx"
    const val DETAIL_DN50_FILE = "realesr_dn50.onnx"
    const val DETAIL_WDN_FILE = "realesr_wdn.onnx"
    const val DETAIL_X4V3_FILE = "realesr_x4v3.onnx"
    const val DETAIL_X2_FILE = "realesrgan_x2plus.onnx"
    const val LOWLIGHT_FILE = "retinexformer_lol_v2_real.onnx"
    const val SKY_FILE = "skywater_segformer_b2_fp32.onnx"

    val packs: List<AiModelPack> = listOf(
        AiModelPack(
            id = PORTRAIT_ID,
            name = "Portrait & Depth",
            summary = "Subject matte, depth map, and object mask",
            description = "MODNet finds soft portrait edges and hair. Depth Anything V2 " +
                "Small maps near and far for focus effects and portrait lighting. U2Netp " +
                "adds a light single-object mask for non-portrait photos. Runs one model " +
                "at a time so 4 GB phones only need one session in memory.",
            files = listOf(
                AiPackFile(
                    fileName = MODNET_FILE,
                    url = "https://huggingface.co/Xenova/modnet/resolve/" +
                        "fa2fa546052fba4c08921230a26cc69a333fca12/onnx/model.onnx",
                    sha256 = "07c308cf0fc7e6e8b2065a12ed7fc07e1de8febb7dc7839d7b7f15dd66584df9",
                    bytes = 25_888_640L,
                ),
                AiPackFile(
                    fileName = DEPTH_FILE,
                    url = "https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/" +
                        "4472b7362082ad9968fee890ca0f1e5aca36b93d/onnx/model.onnx",
                    sha256 = "afb6a5c28f3b6bf1618c6e43f02073ef9dfdc70e937502d51603e57b0a1df10c",
                    bytes = 99_060_839L,
                ),
                AiPackFile(
                    fileName = U2NETP_FILE,
                    url = "https://huggingface.co/BritishWerewolf/U-2-Netp/resolve/" +
                        "7112208dbac3a3642496c8d54e2f0f9bb3dc1dc8/onnx/model.onnx",
                    sha256 = "309c8469258dda742793dce0ebea8e6dd393174f89934733ecc8b14c76f4ddd8",
                    bytes = 4_574_861L,
                ),
            ),
            minRamGb = 4,
            speed = "2 to 5 seconds first analysis",
            bestFor = "Portrait blur, depth lighting, cutout",
            license = "Apache-2.0",
            sourceLabel = "Hugging Face: Xenova/modnet, onnx-community/depth-anything-v2-small, BritishWerewolf/U-2-Netp",
            sourceUrl = "https://huggingface.co/Xenova/modnet",
        ),
        AiModelPack(
            id = SELECT_ID,
            name = "Tap Select",
            summary = "Tap an object to make a precise selection mask",
            description = "SlimSAM finds a person, building, tree, sky area, or object from one tap. " +
                "Use it as a Regions mask source, then refine with the brush. Runs offline and uses " +
                "about 14 MB of quantized ONNX weights.",
            files = listOf(
                AiPackFile(
                    fileName = SELECT_ENCODER_FILE,
                    url = "https://huggingface.co/Xenova/slimsam-77-uniform/resolve/" +
                        "main/onnx/vision_encoder_quantized.onnx",
                    sha256 = "cce23c7b2e5d4f330932738fb67ba518e04b0d99ccdd1cccd22a7da4e01f2971",
                    bytes = 8_882_165L,
                ),
                AiPackFile(
                    fileName = SELECT_DECODER_FILE,
                    url = "https://huggingface.co/Xenova/slimsam-77-uniform/resolve/" +
                        "main/onnx/prompt_encoder_mask_decoder_quantized.onnx",
                    sha256 = "cb90b279f549d2cab7fd6e20c38522438c65d84bdcca3d2a764cff7d857fdce2",
                    bytes = 4_903_810L,
                ),
            ),
            minRamGb = 4,
            speed = "3 to 8 seconds per tap",
            bestFor = "Tap-to-select in Regions",
            license = "Apache-2.0",
            sourceLabel = "Hugging Face: Xenova/slimsam-77-uniform",
            sourceUrl = "https://huggingface.co/Xenova/slimsam-77-uniform",
        ),
        AiModelPack(
            id = DETAIL_ID,
            name = "Detail 2x",
            summary = "AI detail boost and 2x upscale",
            description = "Native Real-ESRGAN x2plus for true double resolution, plus General " +
                "x4v3 texture variants for Detail Boost and cleanup. Tiles stream into the final " +
                "image, so full-resolution 2x is limited by output memory rather than a 4 MP cap.",
            files = listOf(
                AiPackFile(
                    fileName = DETAIL_X2_FILE,
                    url = "https://huggingface.co/swyrocks/unfade-realesrgan-x2plus-onnx/resolve/" +
                        "main/realesrgan-x2plus.onnx",
                    sha256 = "4f17d96ebe9ece84257464c574d93a3cc3e7604da2097815e02952a1c84c1cb9",
                    bytes = 67_156_252L,
                ),
                AiPackFile(
                    fileName = DETAIL_DN50_FILE,
                    url = "https://huggingface.co/openpixels-app/browser-models/resolve/" +
                        "ec1d34d7c217d83d825ccaa653a17d6c0dd8339b/realesr_general_x4v3_dn50.onnx",
                    sha256 = "b345bc59c38dbb78d871b5adf9519c475fe243c198f70cc9d0b97a464715d50b",
                    bytes = 4_866_422L,
                ),
                AiPackFile(
                    fileName = DETAIL_WDN_FILE,
                    url = "https://huggingface.co/openpixels-app/browser-models/resolve/" +
                        "ec1d34d7c217d83d825ccaa653a17d6c0dd8339b/realesr_general_wdn_x4v3.onnx",
                    sha256 = "be536211515f088de05f1aa799a8079e92f49978b47aad6cec007f9fca62bb68",
                    bytes = 4_866_422L,
                ),
                AiPackFile(
                    fileName = DETAIL_X4V3_FILE,
                    url = "https://huggingface.co/openpixels-app/browser-models/resolve/" +
                        "ec1d34d7c217d83d825ccaa653a17d6c0dd8339b/realesr_general_x4v3.onnx",
                    sha256 = "0e121299bf9b23a764d3f9e2120d0d0727d5ac5032e03a46cb78d28bcc7c6872",
                    bytes = 4_866_422L,
                ),
            ),
            minRamGb = 6,
            speed = "Minutes for large 2x exports",
            bestFor = "Full-resolution 2x, crops, old photos",
            license = "BSD-3-Clause",
            sourceLabel = "Hugging Face: swyrocks/unfade-realesrgan-x2plus-onnx, openpixels-app/browser-models",
            sourceUrl = "https://huggingface.co/swyrocks/unfade-realesrgan-x2plus-onnx",
        ),
        AiModelPack(
            id = LOWLIGHT_ID,
            name = "Clean Detail",
            summary = "Low-light exposure and color recovery",
            description = "Retinexformer low-light enhancement, exported to ONNX. It is gated " +
                "so already bright photos stay untouched, and a strength slider blends the " +
                "correction over the original texture. Also available as a capture-time camera " +
                "step that stays editable in the sidecar.",
            files = listOf(
                AiPackFile(
                    fileName = LOWLIGHT_FILE,
                    url = "https://raw.githubusercontent.com/Kazuhito00/Retinexformer-ONNX-Sample/" +
                        "f5316eff1503bbb9d24876317d2864b6cd44b573/onnx_models/" +
                        "retinexformer_lol_v2_real.onnx",
                    sha256 = "2ea4c406329c4835480607b6fcafbdffcc38e74ae6066ca1bcfb28bd85cbdcf5",
                    bytes = 6_811_759L,
                ),
            ),
            minRamGb = 4,
            speed = "2 to 8 seconds",
            bestFor = "Night, indoor, underexposed photos",
            license = "MIT (code); check dataset notices",
            sourceLabel = "GitHub: Kazuhito00/Retinexformer-ONNX-Sample",
            sourceUrl = "https://github.com/Kazuhito00/Retinexformer-ONNX-Sample",
        ),
        AiModelPack(
            id = SKY_ID,
            name = "Sky Grade",
            summary = "Sky mask for grading and sky swap",
            description = "SkyWater SegFormer B2 finds the sky and separates water and people. " +
                "The soft mask feeds sky-only grading controls and Merona Skies replacement. " +
                "No sky detected means the tool stays off with a clear message.",
            files = listOf(
                AiPackFile(
                    fileName = SKY_FILE,
                    url = "https://huggingface.co/Realcat/skywater_seg/resolve/" +
                        "dac255883ec5faf508561a47172096bfd8708db0/skywater_segformer_b2_fp32.onnx",
                    sha256 = "e4e9a6927c2d910c3243f86e392b18da715b41c03e6e6f41672f8f6b8eaa71b5",
                    bytes = 99_310_780L,
                ),
            ),
            minRamGb = 4,
            speed = "1 to 3 seconds first analysis",
            bestFor = "Outdoor skies, clouds, horizons",
            license = "MIT (confirm upstream notice)",
            sourceLabel = "Hugging Face: Realcat/skywater_seg",
            sourceUrl = "https://huggingface.co/Realcat/skywater_seg",
        ),
        AiModelPack(
            id = SKIES_ID,
            name = "Merona Skies",
            summary = "Five photographic sky plates for Sky Swap",
            description = "Real 2K HDR sky captures from Poly Haven, tone mapped on the phone and " +
                "matched to each photo's light. Clear Day, Golden Hour, Dusk, Storm, and Night. " +
                "CC0 sources. No procedural gradients.",
            files = listOf(
                AiPackFile(
                    fileName = "kloofendal_48d_partly_cloudy_puresky_2k.hdr",
                    url = "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/2k/kloofendal_48d_partly_cloudy_puresky_2k.hdr",
                    sha256 = "5244534e9cf5b606f2ff513aa00ddb161b0a4826ffd88a0d3bd03ac29247d198",
                    bytes = 5_451_493L,
                ),
                AiPackFile(
                    fileName = "qwantani_sunset_puresky_2k.hdr",
                    url = "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/2k/qwantani_sunset_puresky_2k.hdr",
                    sha256 = "d66e08231e9c09ca40c6d035214ae8efb638782745c82addbb2a063fa32cabef",
                    bytes = 4_171_959L,
                ),
                AiPackFile(
                    fileName = "qwantani_dusk_2_puresky_2k.hdr",
                    url = "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/2k/qwantani_dusk_2_puresky_2k.hdr",
                    sha256 = "440d1b5d29c79bea0985a13777642df6829e80399602a9d5f39bc20203ae6d1b",
                    bytes = 4_612_798L,
                ),
                AiPackFile(
                    fileName = "kloofendal_overcast_puresky_2k.hdr",
                    url = "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/2k/kloofendal_overcast_puresky_2k.hdr",
                    sha256 = "312b1b04b7f10057a4f1418abc59d1166c8933cc93fc72051502edaf8d6b2fcd",
                    bytes = 4_335_717L,
                ),
                AiPackFile(
                    fileName = "qwantani_night_puresky_2k.hdr",
                    url = "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/2k/qwantani_night_puresky_2k.hdr",
                    sha256 = "d458fe7f20969d89eedbb7ae12d346abf68c86d844235696e7d70baad3e04cf0",
                    bytes = 5_461_210L,
                ),
            ),
            minRamGb = 4,
            speed = "Instant after one-time decode",
            bestFor = "Realistic sky replacement",
            license = "CC0 (Poly Haven)",
            sourceLabel = "Poly Haven pure sky HDRIs (CC0)",
            sourceUrl = "https://polyhaven.com/license",
        ),
    )

    fun byId(id: String?): AiModelPack? = packs.firstOrNull { it.id == id }
}
