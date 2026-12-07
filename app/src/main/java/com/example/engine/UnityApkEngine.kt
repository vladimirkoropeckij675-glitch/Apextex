package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import com.example.model.ExtractedTexture
import com.example.model.LoadedPackageInfo
import com.example.model.OperationProgress
import com.example.model.OperationType
import com.example.model.ScanPackageResult
import com.example.model.TextureSourceType
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Core Unity APK & Asset texture scanner, PNG converter, batch folder exporter,
 * texture injector, and signed APK rebuilder.
 */
class UnityApkEngine {

  private fun workspaceRoot(context: Context): File =
    File(context.cacheDir, "apex_studio_workspace").apply { mkdirs() }

  private fun resetWorkspace(context: Context): File {
    val root = workspaceRoot(context)
    root.deleteRecursively()
    root.mkdirs()
    File(root, "extracted_pngs").mkdirs()
    File(root, "replacements").mkdirs()
    return root
  }

  /**
   * Copies the user-selected Unity game file (.apk, .zip, .obb, .assets, .unity3d, .bundle),
   * deeply scans all Unity SerializedFiles, UnityFS bundles, streaming .resS files, and direct APK images,
   * decodes every texture to a PNG file, and emits live progress updates.
   */
  suspend fun scanGamePackage(
    context: Context,
    sourceUri: Uri,
    displayName: String,
    onProgress: (OperationProgress) -> Unit,
  ): ScanPackageResult =
    withContext(Dispatchers.IO) {
      val root = resetWorkspace(context)
      val extractedDir = File(root, "extracted_pngs")
      val safeFileName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
      val cachedFile = File(root, "source_$safeFileName")

      onProgress(
        OperationProgress(
          type = OperationType.SCANNING,
          phaseLabel = "Loading game file into workspace…",
          currentItem = displayName,
          completed = 0,
          total = 100,
          fraction = 0.04f,
        )
      )

      // 1. Copy selected file from SAF Uri to workspace cache
      val totalBytes = queryFileSize(context, sourceUri)
      context.contentResolver.openInputStream(sourceUri)?.use { input ->
        FileOutputStream(cachedFile).use { output ->
          val buffer = ByteArray(64 * 1024)
          var copied = 0L
          var read: Int
          while (input.read(buffer).also { read = it } != -1) {
            output.write(buffer, 0, read)
            copied += read
            if (totalBytes > 0) {
              val copyFrac = (copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
              onProgress(
                OperationProgress(
                  type = OperationType.SCANNING,
                  phaseLabel = "Copying game package…",
                  currentItem = displayName,
                  completed = (copyFrac * 100).toInt(),
                  total = 100,
                  fraction = 0.04f + copyFrac * 0.16f,
                )
              )
            }
          }
        }
      } ?: throw IllegalStateException("Unable to open selected file.")

      val fileSize = cachedFile.length()
      val isZip = isZipMagic(cachedFile)
      val textures = ArrayList<ExtractedTexture>()
      var totalFilesScanned = 0
      var unityContainersFound = 0

      if (isZip) {
        ZipFile(cachedFile).use { zip ->
          val allEntries =
            zip.entries().toList().filter { entry ->
              !entry.isDirectory && isSafeZipPath(entry.name)
            }
          totalFilesScanned = allEntries.size

          // Index streaming .resS / .resource entries by basename and full path for instant lookup
          val resourceEntries = HashMap<String, ZipEntry>()
          for (entry in allEntries) {
            val lower = entry.name.lowercase(Locale.US)
            if (lower.endsWith(".ress") || lower.endsWith(".resource")) {
              resourceEntries[entry.name] = entry
              val baseName = entry.name.substringAfterLast('/')
              resourceEntries[baseName] = entry
            }
          }

          // Group split Unity files: e.g. assets/bin/Data/sharedassets0.assets.split0, .split1...
          val splitGroups = LinkedHashMap<String, MutableList<Pair<Int, ZipEntry>>>()
          val nonSplitEntries = ArrayList<ZipEntry>()
          val splitRegex = Regex("""^(.+)\.split(\d+)$""")

          for (entry in allEntries) {
            val match = splitRegex.matchEntire(entry.name)
            if (match != null) {
              val basePath = match.groupValues[1]
              val splitIndex = match.groupValues[2].toIntOrNull() ?: 0
              splitGroups.getOrPut(basePath) { mutableListOf() }.add(splitIndex to entry)
            } else {
              nonSplitEntries.add(entry)
            }
          }

          val candidateUnityEntries =
            nonSplitEntries.filter { isCandidateUnityContainer(it.name) }
          val directImageEntries =
            nonSplitEntries.filter { isDirectImageEntry(it.name) }

          val totalWorkItems = (splitGroups.size + candidateUnityEntries.size + directImageEntries.size).coerceAtLeast(1)
          var completedItems = 0

          fun reportStep(phase: String, itemName: String) {
            completedItems++
            val frac = 0.20f + 0.78f * (completedItems.toFloat() / totalWorkItems.toFloat()).coerceIn(0f, 1f)
            onProgress(
              OperationProgress(
                type = OperationType.SCANNING,
                phaseLabel = phase,
                currentItem = itemName,
                completed = completedItems,
                total = totalWorkItems,
                fraction = frac,
              )
            )
          }

          // 2A. Scan reassembled split Unity asset containers
          for ((basePath, parts) in splitGroups) {
            val sortedParts = parts.sortedBy { it.first }
            val shortName = basePath.substringAfterLast('/')
            reportStep("Scanning split Unity asset…", shortName)
            val totalPartSize = sortedParts.sumOf { it.second.size.coerceAtLeast(0L) }
            if (totalPartSize in 64..(140L * 1024L * 1024L)) {
              val merged = ByteArrayOutputStream(totalPartSize.toInt())
              for ((_, partEntry) in sortedParts) {
                zip.getInputStream(partEntry).use { it.copyTo(merged) }
              }
              val bytes = merged.toByteArray()
              val extracted =
                extractFromUnityBytes(
                  bytes = bytes,
                  containerPath = basePath,
                  extractedDir = extractedDir,
                  isSplit = true,
                  splitPartPaths = sortedParts.map { it.second.name },
                  streamResolver = { streamPath, offset, size ->
                    resolveStreamFromZip(zip, resourceEntries, basePath, streamPath, offset, size)
                  },
                )
              if (extracted.isNotEmpty()) {
                unityContainersFound++
                textures.addAll(extracted)
              }
            }
          }

          // 2B. Scan standard Unity SerializedFiles & UnityFS bundles inside APK
          for (entry in candidateUnityEntries) {
            val shortName = entry.name.substringAfterLast('/')
            reportStep("Scanning Unity assets…", shortName)
            if (entry.size in 64..(140L * 1024L * 1024L)) {
              val bytes = zip.getInputStream(entry).use { it.readBytes() }
              val extracted =
                extractFromUnityBytes(
                  bytes = bytes,
                  containerPath = entry.name,
                  extractedDir = extractedDir,
                  isSplit = false,
                  splitPartPaths = emptyList(),
                  streamResolver = { streamPath, offset, size ->
                    resolveStreamFromZip(zip, resourceEntries, entry.name, streamPath, offset, size)
                  },
                )
              if (extracted.isNotEmpty()) {
                unityContainersFound++
                textures.addAll(extracted)
              }
            }
          }

          // 2C. Scan direct image textures in APK (StreamingAssets, res/drawable, res/mipmap, assets)
          for (entry in directImageEntries) {
            val shortName = entry.name.substringAfterLast('/')
            reportStep("Converting APK images to PNG…", shortName)
            if (entry.size in 16..(24L * 1024L * 1024L)) {
              try {
                val rawBytes = zip.getInputStream(entry).use { it.readBytes() }
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                  val id = "apk_${UUID.randomUUID()}"
                  val pngFile = File(extractedDir, "$id.png")
                  FileOutputStream(pngFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                  }
                  val extLabel = entry.name.substringAfterLast('.', "PNG").uppercase(Locale.US)
                  textures.add(
                    ExtractedTexture(
                      id = id,
                      name = entry.name.substringAfterLast('/').substringBeforeLast('.'),
                      sourceType = TextureSourceType.APK_DIRECT_IMAGE,
                      containerZipPath = entry.name,
                      originalFormatLabel = extLabel,
                      width = bmp.width,
                      height = bmp.height,
                      extractedPngFile = pngFile,
                    )
                  )
                  bmp.recycle()
                }
              } catch (_: Throwable) {
                // Skip unreadable/9-patch compiled images safely
              }
            }
          }
        }
      } else {
        // Standalone Unity file (.assets / .unity3d / .bundle)
        totalFilesScanned = 1
        onProgress(
          OperationProgress(
            type = OperationType.SCANNING,
            phaseLabel = "Parsing standalone Unity asset…",
            currentItem = displayName,
            completed = 1,
            total = 2,
            fraction = 0.50f,
          )
        )
        val bytes = cachedFile.readBytes()
        val extracted =
          extractFromUnityBytes(
            bytes = bytes,
            containerPath = displayName,
            extractedDir = extractedDir,
            isSplit = false,
            splitPartPaths = emptyList(),
            streamResolver = { _, _, _ -> null },
            standalone = true,
          )
        if (extracted.isNotEmpty()) {
          unityContainersFound = 1
          textures.addAll(extracted)
        }
      }

      // Sort: Unity textures first, then larger/named textures nicely
      textures.sortWith(
        compareByDescending<ExtractedTexture> { it.isUnityTexture }
          .thenBy { it.name.lowercase(Locale.US) }
      )

      onProgress(
        OperationProgress(
          type = OperationType.SCANNING,
          phaseLabel = "Scan complete",
          currentItem = "${textures.size} textures extracted to PNG",
          completed = textures.size,
          total = textures.size.coerceAtLeast(1),
          fraction = 1f,
        )
      )

      ScanPackageResult(
        packageInfo =
          LoadedPackageInfo(
            displayName = displayName,
            sourceCacheFile = cachedFile,
            isApkArchive = isZip,
            totalFilesScanned = totalFilesScanned,
            unityContainersFound = unityContainersFound,
            fileSizeBytes = fileSize,
          ),
        textures = textures,
      )
    }

  private fun extractFromUnityBytes(
    bytes: ByteArray,
    containerPath: String,
    extractedDir: File,
    isSplit: Boolean,
    splitPartPaths: List<String>,
    streamResolver: (streamPath: String, offset: Long, size: Int) -> ByteArray?,
    standalone: Boolean = false,
  ): List<ExtractedTexture> {
    val result = ArrayList<ExtractedTexture>()

    // 1. Check UnityFS AssetBundle
    val bundle = UnityFsBundle.parseOrNull(bytes)
    if (bundle != null) {
      val bundleResourceMap = bundle.entries.associateBy { it.path.substringAfterLast('/') }
      for (entry in bundle.entries) {
        if (entry.path.endsWith(".resS", ignoreCase = true) || entry.path.endsWith(".resource", ignoreCase = true)) {
          continue
        }
        val serialized = UnitySerializedFile.parseOrNull(entry.data) ?: continue
        for (tex in serialized.textures) {
          val rawPixels =
            resolveTextureRawBytes(tex) { sPath, off, sz ->
              val base = sPath.substringAfterLast('/')
              val resEntry = bundleResourceMap[base]
              if (resEntry != null && off >= 0 && sz > 0 && off + sz <= resEntry.data.size) {
                resEntry.data.copyOfRange(off.toInt(), (off + sz).toInt())
              } else {
                streamResolver(sPath, off, sz)
              }
            } ?: continue

          val bmp = UnityTextureDecoder.decodeToBitmap(rawPixels, tex.width, tex.height, tex.textureFormat) ?: continue
          val id = "ufs_${UUID.randomUUID()}"
          val pngFile = File(extractedDir, "$id.png")
          FileOutputStream(pngFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
          }
          bmp.recycle()

          result.add(
            ExtractedTexture(
              id = id,
              name = tex.name,
              sourceType =
                if (standalone) TextureSourceType.STANDALONE_UNITY_FILE
                else TextureSourceType.UNITY_FS_BUNDLE,
              containerZipPath = containerPath,
              innerBundlePath = entry.path,
              pathId = tex.pathId,
              originalFormatLabel = tex.textureFormat.label,
              width = tex.width,
              height = tex.height,
              extractedPngFile = pngFile,
              isSplitAsset = isSplit,
              splitPartPaths = splitPartPaths,
            )
          )
        }
      }
      return result
    }

    // 2. Check Unity SerializedFile (.assets / level* / resources.assets)
    val serialized = UnitySerializedFile.parseOrNull(bytes) ?: return emptyList()
    for (tex in serialized.textures) {
      val rawPixels = resolveTextureRawBytes(tex, streamResolver) ?: continue
      val bmp = UnityTextureDecoder.decodeToBitmap(rawPixels, tex.width, tex.height, tex.textureFormat) ?: continue
      val id = "uasset_${UUID.randomUUID()}"
      val pngFile = File(extractedDir, "$id.png")
      FileOutputStream(pngFile).use { fos ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
      }
      bmp.recycle()

      result.add(
        ExtractedTexture(
          id = id,
          name = tex.name,
          sourceType =
            if (standalone) TextureSourceType.STANDALONE_UNITY_FILE
            else TextureSourceType.UNITY_SERIALIZED_ASSET,
          containerZipPath = containerPath,
          innerBundlePath = null,
          pathId = tex.pathId,
          originalFormatLabel = tex.textureFormat.label,
          width = tex.width,
          height = tex.height,
          extractedPngFile = pngFile,
          isSplitAsset = isSplit,
          splitPartPaths = splitPartPaths,
        )
      )
    }
    return result
  }

  private fun resolveTextureRawBytes(
    tex: ParsedUnityTexture2D,
    streamResolver: (String, Long, Int) -> ByteArray?,
  ): ByteArray? {
    if (tex.imageData.isNotEmpty()) return tex.imageData
    if (tex.streamSize > 0 && tex.streamPath.isNotEmpty()) {
      return streamResolver(tex.streamPath, tex.streamOffset, tex.streamSize)
    }
    return null
  }

  private fun resolveStreamFromZip(
    zip: ZipFile,
    resourceEntries: Map<String, ZipEntry>,
    containerPath: String,
    streamPath: String,
    offset: Long,
    size: Int,
  ): ByteArray? {
    if (offset < 0 || size <= 0 || size > 64 * 1024 * 1024) return null
    val baseName = streamPath.substringAfterLast('/')
    val dirPrefix = containerPath.substringBeforeLast('/', "")
    val sameDirCandidate = if (dirPrefix.isNotEmpty()) "$dirPrefix/$baseName" else baseName
    val entry = resourceEntries[sameDirCandidate] ?: resourceEntries[baseName] ?: return null
    return try {
      zip.getInputStream(entry).use { input ->
        skipFully(input, offset)
        val out = ByteArray(size)
        var readTotal = 0
        while (readTotal < size) {
          val n = input.read(out, readTotal, size - readTotal)
          if (n <= 0) break
          readTotal += n
        }
        if (readTotal == size) out else null
      }
    } catch (_: Throwable) {
      null
    }
  }

  private fun skipFully(input: InputStream, bytesToSkip: Long) {
    var rem = bytesToSkip
    val buf = ByteArray(8192)
    while (rem > 0) {
      val skipped = input.skip(rem)
      if (skipped > 0) {
        rem -= skipped
      } else {
        val r = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
        if (r <= 0) break
        rem -= r
      }
    }
  }

  /**
   * Loads a user-picked replacement image from Android Photo Picker or Files,
   * optionally resizes it cleanly to match original Unity texture dimensions, and saves a replacement PNG.
   */
  suspend fun prepareReplacement(
    context: Context,
    texture: ExtractedTexture,
    imageUri: Uri,
    matchOriginalDimensions: Boolean,
  ): ExtractedTexture =
    withContext(Dispatchers.IO) {
      val decoded =
        context.contentResolver.openInputStream(imageUri)?.use { stream ->
          BitmapFactory.decodeStream(stream)
        } ?: throw IllegalStateException("Could not decode the selected replacement image.")

      val finalBitmap =
        if (matchOriginalDimensions && (decoded.width != texture.width || decoded.height != texture.height)) {
          val scaled = Bitmap.createScaledBitmap(decoded, texture.width, texture.height, true)
          if (scaled !== decoded) decoded.recycle()
          scaled
        } else {
          decoded
        }

      val repDir = File(workspaceRoot(context), "replacements").apply { mkdirs() }
      val repFile = File(repDir, "${texture.id}_mod_${System.currentTimeMillis()}.png")
      FileOutputStream(repFile).use { fos ->
        finalBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
      }
      val w = finalBitmap.width
      val h = finalBitmap.height
      finalBitmap.recycle()

      texture.copy(
        replacementPngFile = repFile,
        replacementWidth = w,
        replacementHeight = h,
      )
    }

  /**
   * Batch-exports all extracted PNG textures to a user-selected device directory via SAF DocumentTree,
   * reporting live progress for each exported PNG file.
   */
  suspend fun exportAllTexturesToFolder(
    context: Context,
    treeUri: Uri,
    packageName: String,
    textures: List<ExtractedTexture>,
    onProgress: (OperationProgress) -> Unit,
  ): Int =
    withContext(Dispatchers.IO) {
      if (textures.isEmpty()) return@withContext 0
      val resolver = context.contentResolver
      val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)

      val folderName = "ApexTex_${packageName.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9_-]"), "_")}"
      val targetDirUri =
        try {
          DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            folderName,
          ) ?: parentDocUri
        } catch (_: Throwable) {
          parentDocUri
        }

      val usedNames = HashSet<String>()
      var exportedCount = 0
      val total = textures.size

      for ((index, tex) in textures.withIndex()) {
        val base = tex.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "texture_$index" }
        var candidate = "$base.png"
        var suffix = 1
        while (!usedNames.add(candidate.lowercase(Locale.US))) {
          candidate = "${base}_${suffix++}.png"
        }

        onProgress(
          OperationProgress(
            type = OperationType.EXPORTING_PNGS,
            phaseLabel = "Exporting PNG textures…",
            currentItem = candidate,
            completed = index,
            total = total,
            fraction = index.toFloat() / total.toFloat(),
          )
        )

        val fileUri =
          DocumentsContract.createDocument(resolver, targetDirUri, "image/png", candidate)
        if (fileUri != null) {
          resolver.openOutputStream(fileUri)?.use { out ->
            tex.activeFile.inputStream().use { inp -> inp.copyTo(out) }
          }
          exportedCount++
        }
      }

      onProgress(
        OperationProgress(
          type = OperationType.EXPORTING_PNGS,
          phaseLabel = "Export complete",
          currentItem = "$exportedCount PNG files saved",
          completed = total,
          total = total,
          fraction = 1f,
        )
      )
      exportedCount
    }

  /**
   * Exports a single texture PNG to a SAF file Uri.
   */
  suspend fun exportSingleTexture(
    context: Context,
    targetUri: Uri,
    texture: ExtractedTexture,
  ) =
    withContext(Dispatchers.IO) {
      context.contentResolver.openOutputStream(targetUri)?.use { out ->
        texture.activeFile.inputStream().use { inp -> inp.copyTo(out) }
      } ?: throw IllegalStateException("Unable to write PNG file.")
    }

  /**
   * Patches every modified Unity Texture2D (inside .assets / split .assets / UnityFS bundles)
   * and direct APK image, repacks the APK cleanly preserving STORED native libs/resources.arsc,
   * signs it with ApexMods V1 JAR signature, and saves the finished APK to `outputUri`.
   */
  suspend fun rebuildAndSavePackage(
    context: Context,
    packageInfo: LoadedPackageInfo,
    textures: List<ExtractedTexture>,
    outputUri: Uri,
    onProgress: (OperationProgress) -> Unit,
  ): Int =
    withContext(Dispatchers.IO) {
      val modified = textures.filter { it.isModified }

      if (!packageInfo.isApkArchive) {
        // Standalone Unity file rebuild
        onProgress(
          OperationProgress(
            type = OperationType.BUILDING_APK,
            phaseLabel = "Patching Unity asset file…",
            currentItem = packageInfo.displayName,
            completed = 1,
            total = 2,
            fraction = 0.5f,
          )
        )
        val originalBytes = packageInfo.sourceCacheFile.readBytes()
        val patchedBytes = patchStandaloneUnityBytes(originalBytes, modified)
        context.contentResolver.openOutputStream(outputUri)?.use { it.write(patchedBytes) }
          ?: throw IllegalStateException("Failed to save patched Unity file.")
        onProgress(
          OperationProgress(
            type = OperationType.BUILDING_APK,
            phaseLabel = "Build complete",
            currentItem = packageInfo.displayName,
            completed = 2,
            total = 2,
            fraction = 1f,
          )
        )
        return@withContext modified.size
      }

      // Full APK rebuild + signing
      val patchedZipEntries = HashMap<String, ByteArray>()

      // 1. Patch direct APK images
      val directMods = modified.filter { it.sourceType == TextureSourceType.APK_DIRECT_IMAGE }
      for ((idx, tex) in directMods.withIndex()) {
        onProgress(
          OperationProgress(
            type = OperationType.BUILDING_APK,
            phaseLabel = "Encoding replaced APK images…",
            currentItem = tex.name,
            completed = idx,
            total = modified.size.coerceAtLeast(1),
            fraction = 0.05f + 0.15f * ((idx + 1f) / modified.size.coerceAtLeast(1)),
          )
        )
        val bmp = BitmapFactory.decodeFile(tex.activeFile.absolutePath) ?: continue
        val baos = ByteArrayOutputStream()
        val lowerPath = tex.containerZipPath.lowercase(Locale.US)
        val fmt =
          when {
            lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg") -> Bitmap.CompressFormat.JPEG
            else -> Bitmap.CompressFormat.PNG
          }
        bmp.compress(fmt, 95, baos)
        bmp.recycle()
        patchedZipEntries[tex.containerZipPath] = baos.toByteArray()
      }

      // 2. Patch Unity SerializedFiles & UnityFS bundles inside the APK
      val unityModsByContainer =
        modified
          .filter { it.sourceType != TextureSourceType.APK_DIRECT_IMAGE }
          .groupBy { it.containerZipPath }

      ZipFile(packageInfo.sourceCacheFile).use { zip ->
        val totalContainers = unityModsByContainer.size.coerceAtLeast(1)
        var containerIdx = 0

        for ((containerPath, mods) in unityModsByContainer) {
          containerIdx++
          onProgress(
            OperationProgress(
              type = OperationType.BUILDING_APK,
              phaseLabel = "Injecting Unity Texture2D assets…",
              currentItem = containerPath.substringAfterLast('/'),
              completed = containerIdx,
              total = totalContainers,
              fraction = 0.20f + 0.25f * (containerIdx.toFloat() / totalContainers.toFloat()),
            )
          )

          val isSplit = mods.first().isSplitAsset
          val splitPaths = mods.first().splitPartPaths

          val originalContainerBytes =
            if (isSplit && splitPaths.isNotEmpty()) {
              val merged = ByteArrayOutputStream()
              for (sp in splitPaths) {
                val e = zip.getEntry(sp) ?: continue
                zip.getInputStream(e).use { it.copyTo(merged) }
              }
              merged.toByteArray()
            } else {
              val e = zip.getEntry(containerPath) ?: continue
              zip.getInputStream(e).use { it.readBytes() }
            }

          val patchedBytes = patchStandaloneUnityBytes(originalContainerBytes, mods)

          if (isSplit && splitPaths.isNotEmpty()) {
            // Re-split into the original chunk sizes (with the last chunk absorbing any extra bytes)
            val originalPartSizes = splitPaths.map { zip.getEntry(it)?.size?.toInt() ?: 0 }
            var offset = 0
            for ((partIdx, sp) in splitPaths.withIndex()) {
              val isLast = partIdx == splitPaths.lastIndex
              val chunkLen =
                if (isLast) (patchedBytes.size - offset).coerceAtLeast(0)
                else minOf(originalPartSizes[partIdx].coerceAtLeast(0), patchedBytes.size - offset)
              val chunk =
                if (chunkLen > 0) patchedBytes.copyOfRange(offset, offset + chunkLen) else ByteArray(0)
              patchedZipEntries[sp] = chunk
              offset += chunkLen
            }
          } else {
            patchedZipEntries[containerPath] = patchedBytes
          }
        }

        // 3. Repack entire APK into OutputStream & compute JAR V1 signatures
        val entriesToCopy =
          zip.entries().toList().filter { entry ->
            !entry.isDirectory &&
              isSafeZipPath(entry.name) &&
              !isOldSignatureFile(entry.name)
          }

        val totalEntries = entriesToCopy.size.coerceAtLeast(1)
        val entryDigests = LinkedHashMap<String, String>(entriesToCopy.size)

        context.contentResolver.openOutputStream(outputUri)?.use { rawOut ->
          ZipOutputStream(rawOut).use { zos ->
            for ((idx, entry) in entriesToCopy.withIndex()) {
              if (idx % 12 == 0 || idx == totalEntries - 1) {
                onProgress(
                  OperationProgress(
                    type = OperationType.BUILDING_APK,
                    phaseLabel = "Repacking APK archive…",
                    currentItem = entry.name.substringAfterLast('/'),
                    completed = idx + 1,
                    total = totalEntries,
                    fraction = 0.45f + 0.45f * ((idx + 1f) / totalEntries.toFloat()),
                  )
                )
              }

              val entryBytes =
                patchedZipEntries[entry.name] ?: zip.getInputStream(entry).use { it.readBytes() }

              entryDigests[entry.name] = ApkJarSigner.sha256Base64(entryBytes)

              val mustStore = shouldStoreUncompressed(entry.name, entry.method)
              val newEntry = ZipEntry(entry.name)
              if (mustStore) {
                newEntry.method = ZipEntry.STORED
                newEntry.size = entryBytes.size.toLong()
                newEntry.compressedSize = entryBytes.size.toLong()
                val crc = CRC32()
                crc.update(entryBytes)
                newEntry.crc = crc.value
              } else {
                newEntry.method = ZipEntry.DEFLATED
              }
              zos.putNextEntry(newEntry)
              zos.write(entryBytes)
              zos.closeEntry()
            }

            // 4. Generate & write JAR signature (META-INF/MANIFEST.MF, APEXMODS.SF, APEXMODS.RSA)
            onProgress(
              OperationProgress(
                type = OperationType.BUILDING_APK,
                phaseLabel = "Signing rebuilt APK…",
                currentItem = "META-INF/APEXMODS.RSA",
                completed = totalEntries,
                total = totalEntries,
                fraction = 0.94f,
              )
            )
            val sig = ApkJarSigner.signEntries(entryDigests)
            writeDeflatedEntry(zos, "META-INF/MANIFEST.MF", sig.manifestMf)
            writeDeflatedEntry(zos, "META-INF/APEXMODS.SF", sig.signatureSf)
            writeDeflatedEntry(zos, "META-INF/APEXMODS.RSA", sig.signatureBlockRsa)
          }
        } ?: throw IllegalStateException("Unable to open destination APK file for writing.")
      }

      onProgress(
        OperationProgress(
          type = OperationType.BUILDING_APK,
          phaseLabel = "APK built & signed!",
          currentItem = "${modified.size} texture(s) injected",
          completed = 1,
          total = 1,
          fraction = 1f,
        )
      )
      modified.size
    }

  private fun patchStandaloneUnityBytes(
    originalBytes: ByteArray,
    mods: List<ExtractedTexture>,
  ): ByteArray {
    if (mods.isEmpty()) return originalBytes

    // Case 1: UnityFS bundle
    val bundle = UnityFsBundle.parseOrNull(originalBytes)
    if (bundle != null) {
      val modsByInner = mods.groupBy { it.innerBundlePath ?: "" }
      val updatedBundleEntries = HashMap<String, ByteArray>()
      for (entry in bundle.entries) {
        val innerMods = modsByInner[entry.path] ?: continue
        val serialized = UnitySerializedFile.parseOrNull(entry.data) ?: continue
        val replacements = buildReplacementMap(innerMods)
        if (replacements.isNotEmpty()) {
          updatedBundleEntries[entry.path] = serialized.rebuildWithReplacements(replacements)
        }
      }
      return if (updatedBundleEntries.isNotEmpty()) {
        bundle.rebuildWithUpdatedEntries(updatedBundleEntries)
      } else {
        originalBytes
      }
    }

    // Case 2: Unity SerializedFile (.assets)
    val serialized = UnitySerializedFile.parseOrNull(originalBytes) ?: return originalBytes
    val replacements = buildReplacementMap(mods)
    return if (replacements.isNotEmpty()) {
      serialized.rebuildWithReplacements(replacements)
    } else {
      originalBytes
    }
  }

  private fun buildReplacementMap(
    mods: List<ExtractedTexture>,
  ): Map<Long, Triple<Int, Int, ByteArray>> {
    val map = HashMap<Long, Triple<Int, Int, ByteArray>>()
    for (tex in mods) {
      val pid = tex.pathId ?: continue
      val bmp = BitmapFactory.decodeFile(tex.activeFile.absolutePath) ?: continue
      val rgba = UnityTextureDecoder.encodeBitmapToUnityRgba32(bmp)
      val w = bmp.width
      val h = bmp.height
      bmp.recycle()
      map[pid] = Triple(w, h, rgba)
    }
    return map
  }

  private fun writeDeflatedEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
    val entry = ZipEntry(name).apply { method = ZipEntry.DEFLATED }
    zos.putNextEntry(entry)
    zos.write(data)
    zos.closeEntry()
  }

  private fun shouldStoreUncompressed(name: String, originalMethod: Int): Boolean {
    val lower = name.lowercase(Locale.US)
    if (lower == "resources.arsc" || lower.endsWith(".so")) return true
    return originalMethod == ZipEntry.STORED
  }

  private fun isOldSignatureFile(name: String): Boolean {
    val upper = name.uppercase(Locale.US)
    if (!upper.startsWith("META-INF/")) return false
    return upper == "META-INF/MANIFEST.MF" ||
      upper.endsWith(".SF") ||
      upper.endsWith(".RSA") ||
      upper.endsWith(".DSA") ||
      upper.endsWith(".EC")
  }

  private fun isSafeZipPath(name: String): Boolean =
    !name.contains("..") && !name.startsWith("/") && !name.startsWith("\\")

  private fun isZipMagic(file: File): Boolean {
    if (file.length() < 4) return false
    val header = ByteArray(4)
    file.inputStream().use { if (it.read(header) < 4) return false }
    return header[0] == 0x50.toByte() &&
      header[1] == 0x4B.toByte() &&
      (header[2] == 0x03.toByte() || header[2] == 0x05.toByte())
  }

  private fun isCandidateUnityContainer(entryName: String): Boolean {
    val lower = entryName.lowercase(Locale.US)
    if (lower.endsWith(".ress") ||
      lower.endsWith(".resource") ||
      lower.endsWith(".png") ||
      lower.endsWith(".jpg") ||
      lower.endsWith(".jpeg") ||
      lower.endsWith(".webp") ||
      lower.endsWith(".so") ||
      lower.endsWith(".dex") ||
      lower.endsWith(".xml") ||
      lower.endsWith(".arsc") ||
      lower.endsWith(".json") ||
      lower.endsWith(".txt") ||
      lower.endsWith(".ttf") ||
      lower.endsWith(".otf") ||
      lower.endsWith(".ogg") ||
      lower.endsWith(".wav") ||
      lower.endsWith(".mp3") ||
      lower.endsWith(".mp4") ||
      lower.endsWith(".dat") ||
      lower.endsWith(".info") ||
      lower.endsWith(".config") ||
      lower.startsWith("meta-inf/") ||
      lower.startsWith("lib/") ||
      lower.startsWith("res/")
    ) {
      return false
    }
    return lower.startsWith("assets/bin/data/") ||
      lower.endsWith(".assets") ||
      lower.endsWith(".unity3d") ||
      lower.endsWith(".bundle") ||
      lower.endsWith(".assetbundle") ||
      lower.contains("/aa/android/") ||
      lower.contains("/assetbundles/")
  }

  private fun isDirectImageEntry(entryName: String): Boolean {
    val lower = entryName.lowercase(Locale.US)
    if (lower.endsWith(".9.png")) return false // Compiled 9-patch drawables should not be blindly replaced
    val isImgExt =
      lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")
    if (!isImgExt) return false
    return lower.startsWith("assets/") || lower.startsWith("res/drawable") || lower.startsWith("res/mipmap")
  }

  private fun queryFileSize(context: Context, uri: Uri): Long {
    return try {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    } catch (_: Throwable) {
      -1L
    }
  }
}
