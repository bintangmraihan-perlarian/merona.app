package app.merona.photo.ai

import android.app.ActivityManager
import android.content.Context
import java.util.Locale

/** How the ONNX graph wants its pixels and how its output is scaled. */
enum class InpaintRuntime {
    /** MI-GAN pipeline: uint8 RGB in and out, arbitrary input size, 255 means hole. */
    MIGAN_PIPELINE,

    /** 512x512 float RGB in 0..1, mask 1 means hole, output 0..255. */
    LAMA_512,
}

/**
 * One downloadable inpainting model.
 *
 * Everything here is checked before inference: the download is pinned to a
 * specific file and hash, and the app never ships the weights itself.
 */
data class InpaintModel(
    val id: String,
    val name: String,
    val summary: String,
    val description: String,
    val downloadUrl: String,
    val sha256: String,
    val downloadBytes: Long,
    val downloadFileName: String,
    val modelFile: String,
    val runtime: InpaintRuntime,
    val outputScale: Float = 1f,
    val minRamGb: Int,
    val peakMemoryMb: Int,
    val speed: String,
    val bestFor: String,
    val license: String,
    val sourceLabel: String,
    val sourceUrl: String,
) {
    val sizeLabel: String get() = formatBytes(downloadBytes)
}

object ModelCatalog {
    const val MIGAN_ID = "migan"
    const val LAMA_ID = "lama"
    const val LAMA_COMPACT_ID = "lama-compact"

    val models: List<InpaintModel> = listOf(
        InpaintModel(
            id = MIGAN_ID,
            name = "MI-GAN",
            summary = "Fast, small, good for everyday objects",
            description = "A mobile-first GAN trained on Places2 scenes. It is the least " +
                "demanding model here and the best first choice for phones with 4 GB of RAM. " +
                "Small objects and simple backgrounds fill cleanly. Very large holes can look soft.",
            downloadUrl = "https://huggingface.co/CardAnvilModels/MI-GAN-ONNX/resolve/" +
                "9c2a4615bb12ab02b90f13cd5ea2db14bf5bc9d2/migan_pipeline_v2.onnx",
            sha256 = "6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b",
            downloadBytes = 28_079_181L,
            downloadFileName = "migan_pipeline_v2.onnx",
            modelFile = "migan_pipeline_v2.onnx",
            runtime = InpaintRuntime.MIGAN_PIPELINE,
            minRamGb = 4,
            peakMemoryMb = 1024,
            speed = "1 to 3 seconds",
            bestFor = "Small objects, streets, landscapes",
            license = "MIT",
            sourceLabel = "Hugging Face: CardAnvilModels/MI-GAN-ONNX",
            sourceUrl = "https://huggingface.co/CardAnvilModels/MI-GAN-ONNX",
        ),
        InpaintModel(
            id = LAMA_ID,
            name = "LaMa",
            summary = "Best fill quality for large areas",
            description = "Large Mask Inpainting from Samsung AI, exported with fp16-stored " +
                "weights that run in fp32. It handles wide holes and complex backgrounds better " +
                "than MI-GAN, with about half the download of the older fixed-size export. The " +
                "first run takes several seconds while the weights load. Use it on a phone with " +
                "4 GB of RAM or more.",
            downloadUrl = "https://huggingface.co/AUXOUT-TEAM/agit-lama-inpainting/resolve/" +
                "5646fb0bbd8887fac005e0bd3be7047f2211f74b/lama_fp16w.onnx",
            sha256 = "3000bc2ada170e1a4dc5b1926c9a7cefc3bf66892069cbf7e2a2736cb3ccf84a",
            downloadBytes = 102_527_873L,
            downloadFileName = "lama_fp16w.onnx",
            modelFile = "lama_fp16w.onnx",
            runtime = InpaintRuntime.LAMA_512,
            outputScale = 1f,
            minRamGb = 4,
            peakMemoryMb = 1024,
            speed = "4 to 15 seconds",
            bestFor = "Large objects, busy backgrounds",
            license = "Apache-2.0",
            sourceLabel = "Hugging Face: AUXOUT-TEAM/agit-lama-inpainting",
            sourceUrl = "https://huggingface.co/AUXOUT-TEAM/agit-lama-inpainting",
        ),
        InpaintModel(
            id = LAMA_COMPACT_ID,
            name = "LaMa Compact",
            summary = "LaMa fill quality at 37 MB",
            description = "A quantized LaMa export with 4-bit and 8-bit weight storage. It keeps " +
                "LaMa's fill quality for wide holes while using a small download and a fixed " +
                "512 tile. Good for phones with limited storage. For very heavy backgrounds the " +
                "full LaMa export is still the safer choice.",
            downloadUrl = "https://huggingface.co/othytenk/lama-int4-int8/resolve/" +
                "b52ebb642126086fe3da1524a3b1d7629ae4c6a9/lama_int4_int8_r4.onnx",
            sha256 = "4e3b78a253eb4abf21896811c928ffa91214b916e5d6ced24cecdd7999b4aaa1",
            downloadBytes = 36_931_151L,
            downloadFileName = "lama_int4_int8_r4.onnx",
            modelFile = "lama_int4_int8_r4.onnx",
            runtime = InpaintRuntime.LAMA_512,
            outputScale = 1f,
            minRamGb = 4,
            peakMemoryMb = 900,
            speed = "5 to 20 seconds",
            bestFor = "Large objects, low storage",
            license = "Apache-2.0",
            sourceLabel = "Hugging Face: othytenk/lama-int4-int8",
            sourceUrl = "https://huggingface.co/othytenk/lama-int4-int8",
        ),
    )

    fun byId(id: String?): InpaintModel? = models.firstOrNull { it.id == id }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1000) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes.toDouble() / 1000.0
    var unit = 0
    while (value >= 1000.0 && unit < units.lastIndex) {
        value /= 1000.0
        unit++
    }
    return String.format(Locale.US, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
}

/** Total and available RAM, used for the compatibility line in Settings. */
data class DeviceMemory(val totalBytes: Long, val availableBytes: Long) {
    val totalGb: Float get() = totalBytes / (1024f * 1024f * 1024f)

    fun label(): String {
        val total = String.format(Locale.US, "%.1f GB", totalGb)
        val free = formatBytes(availableBytes)
        return "$total total, $free free"
    }

    fun warningFor(model: InpaintModel): String? =
        if (totalGb + 0.15f < model.minRamGb) {
            "This phone may run out of memory with ${model.name}. It asks for about " +
                "${model.minRamGb} GB of RAM."
        } else {
            null
        }
}

object DeviceMemoryReader {
    fun read(context: Context): DeviceMemory {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return DeviceMemory(
            totalBytes = if (info.totalMem > 0) info.totalMem else 4L * 1024 * 1024 * 1024,
            availableBytes = info.availMem.coerceAtLeast(0L),
        )
    }
}
