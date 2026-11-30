package app.toulmin.core.ingest

import app.toulmin.core.BibliographyEntry
import app.toulmin.core.ImportQualityReport
import app.toulmin.core.compareCodeUnits
import app.toulmin.core.extractLatexBibStyle
import app.toulmin.core.normLower

private val VERBATIM_LIKE_ENVS: Set<String> = setOf(
    "verbatim",
    "verbatim*",
    "lstlisting",
    "minted",
    "comment",
    "Verbatim",
    "BVerbatim",
    "LVerbatim",
)

private enum class TexDirectiveKind {
    DOCUMENTCLASS,
    BEGIN_DOCUMENT,
    INCLUDE,
    BIBLIOGRAPHY,
    ADDBIBRESOURCE,
}

private data class TexDirectiveToken(
    val kind: TexDirectiveKind,
    val start: Int,
    val end: Int,
    val arg: String,
)

private data class ScannedTexFile(
    val directives: List<TexDirectiveToken>,
    val hasDocumentClass: Boolean,
    val hasBeginDocument: Boolean,
    val hasIncludeDirective: Boolean,
)

data class TexOffsetSegment(
    val globalStart: Int,
    val globalEnd: Int,
    val file: String,
    val localStart: Int,
    val localEnd: Int,
)

data class TexOffsetMap(
    val segments: List<TexOffsetSegment>,
    val fileLineStarts: Map<String, List<Int>>,
)

data class FileLinePosition(
    val file: String,
    val line: Int,
    val column: Int,
    val localOffset: Int,
)

data class MainTexResolution(
    val ok: Boolean,
    val mainFile: String?,
    val candidates: List<String>,
    val errorCode: IngestionErrorCode?,
    val errorMessage: String?,
)

data class ExpandLatexProjectInput(
    val mainFile: String,
    val files: Map<String, String>,
    val isArchive: Boolean? = null,
    val report: ImportQualityReport? = null,
)

data class ExpandLatexProjectResult(
    val expandedText: String,
    val expandedBytes: Long,
    val mainFile: String,
    val includedFiles: List<String>,
    val offsetMap: TexOffsetMap,
    val documentKind: String,
    val editable: Boolean,
    val limitReached: IngestionErrorCode?,
    val limitMessage: String?,
    val unexpandedFiles: List<String>,
    val cyclesDetected: List<String>,
    val report: ImportQualityReport,
)

data class IngestLatexProjectInput(
    val files: Map<String, String>,
    val mainFile: String? = null,
    val isArchive: Boolean? = null,
    val report: ImportQualityReport? = null,
)

data class IngestLatexProjectResult(
    val ok: Boolean,
    val errorCode: IngestionErrorCode?,
    val errorMessage: String?,
    val mainCandidates: List<String>,
    val expansion: ExpandLatexProjectResult?,
    val bibFilesUsed: List<String>,
    val bibStyle: String?,
    val bibRecords: List<IngestedBibRecord>,
    val bibliographyEntries: List<BibliographyEntry>,
    val bibWarnings: List<String>,
    val skippedBibEntries: Int,
    val report: ImportQualityReport,
)

internal fun isTexWhitespaceCp(cu: Int): Boolean =
    cu == 32 || cu == 9 || cu == 10 || cu == 13

internal fun trimTexSpace(s: String): String {
    var start = 0
    var end = s.length
    while (start < end && isTexWhitespaceCp(s[start].code)) start += 1
    while (end > start && isTexWhitespaceCp(s[end - 1].code)) end -= 1
    return s.substring(start, end)
}

internal fun toNormalizedFileMap(input: Map<String, String>): Map<String, String> {
    val out = LinkedHashMap<String, String>(input.size)
    for ((k, v) in input) {
        val normP = normalizeArchivePath(k)
        out[if (normP is NormalizePathResult.Ok) normP.path else k] = v
    }
    return out
}

private fun isCommentPercent(src: String, pos: Int): Boolean {
    if (src[pos].code != 37) return false
    var bs = 0
    var k = pos - 1
    while (k >= 0 && src[k].code == 92) {
        bs += 1
        k -= 1
    }
    return bs % 2 == 0
}

private fun skipLatexLineComment(src: String, percentPos: Int): Int {
    var p = percentPos + 1
    while (p < src.length && src[p].code != 10 && src[p].code != 13) p += 1
    return p
}

private fun skipOptionalBrackets(src: String, pos: Int): Int {
    var i = pos
    val n = src.length
    while (i < n && isTexWhitespaceCp(src[i].code)) i += 1
    while (i < n && src[i].code == 91) {
        var depth = 1
        i += 1
        while (i < n && depth > 0) {
            val cu = src[i].code
            if (cu == 92) {
                i += 2
                continue
            }
            if (cu == 91) depth += 1 else if (cu == 93) depth -= 1
            i += 1
        }
        while (i < n && isTexWhitespaceCp(src[i].code)) i += 1
    }
    return i
}

private data class BracedArgResult(val arg: String, val end: Int)

private fun readBracedArg(src: String, pos: Int): BracedArgResult? {
    var i = pos
    val n = src.length
    while (i < n && isTexWhitespaceCp(src[i].code)) i += 1
    if (i >= n || src[i].code != 123) return null
    var depth = 0
    val startInner = i + 1
    while (i < n) {
        val cu = src[i].code
        if (cu == 92) {
            i += 2
            continue
        }
        if (cu == 123) {
            depth += 1
        } else if (cu == 125) {
            depth -= 1
            if (depth == 0) {
                return BracedArgResult(trimTexSpace(src.substring(startInner, i)), i + 1)
            }
        }
        i += 1
    }
    return null
}

private fun isIfStarter(cmd: String): Boolean =
    cmd.startsWith("if") && cmd.length >= 3 && cmd != "iff"

private fun scanTexFileDirectives(source: String): ScannedTexFile {
    val directives = ArrayList<TexDirectiveToken>()
    var hasDocumentClass = false
    var hasBeginDocument = false
    var hasIncludeDirective = false

    val n = source.length
    var i = 0
    var ifFalseDepth = 0
    var activeVerbatimEnv: String? = null

    while (i < n) {
        val cu = source[i].code
        if (cu == 37 && isCommentPercent(source, i)) {
            i = skipLatexLineComment(source, i)
            continue
        }
        if (cu != 92) {
            i += 1
            continue
        }
        if (i + 1 >= n) break
        if (!isAsciiLetterCp(source[i + 1].code)) {
            i += 2
            continue
        }

        var cmdEnd = i + 1
        while (cmdEnd < n && isAsciiLetterCp(source[cmdEnd].code)) cmdEnd += 1
        val cmd = source.substring(i + 1, cmdEnd)

        if (activeVerbatimEnv != null) {
            if (cmd == "end") {
                val grp = readBracedArg(source, cmdEnd)
                if (grp != null && grp.arg == activeVerbatimEnv) {
                    activeVerbatimEnv = null
                    i = grp.end
                    continue
                }
            }
            i = cmdEnd
            continue
        }

        if (ifFalseDepth > 0) {
            if (cmd == "fi") {
                ifFalseDepth -= 1
            } else if (isIfStarter(cmd)) {
                ifFalseDepth += 1
            }
            i = cmdEnd
            continue
        }

        if (cmd == "iffalse") {
            ifFalseDepth = 1
            i = cmdEnd
            continue
        }

        when (cmd) {
            "begin" -> {
                val grp = readBracedArg(source, cmdEnd)
                if (grp != null) {
                    if (grp.arg == "document") {
                        hasBeginDocument = true
                        directives.add(TexDirectiveToken(TexDirectiveKind.BEGIN_DOCUMENT, i, grp.end, "document"))
                    } else if (VERBATIM_LIKE_ENVS.contains(grp.arg)) {
                        activeVerbatimEnv = grp.arg
                    }
                    i = grp.end
                    continue
                }
            }
            "documentclass" -> {
                val afterOpt = skipOptionalBrackets(source, cmdEnd)
                val grp = readBracedArg(source, afterOpt)
                hasDocumentClass = true
                directives.add(
                    TexDirectiveToken(
                        TexDirectiveKind.DOCUMENTCLASS,
                        i,
                        grp?.end ?: cmdEnd,
                        grp?.arg ?: "",
                    ),
                )
                i = grp?.end ?: cmdEnd
                continue
            }
            "input", "include", "subfile" -> {
                val grp = readBracedArg(source, cmdEnd)
                if (grp != null && grp.arg.isNotEmpty()) {
                    hasIncludeDirective = true
                    directives.add(TexDirectiveToken(TexDirectiveKind.INCLUDE, i, grp.end, grp.arg))
                    i = grp.end
                    continue
                }
                var p = cmdEnd
                while (p < n && (source[p].code == 32 || source[p].code == 9)) p += 1
                if (p < n && source[p].code != 123 && !isTexWhitespaceCp(source[p].code)) {
                    val argStart = p
                    while (p < n && !isTexWhitespaceCp(source[p].code) && source[p].code != 37) p += 1
                    val rawArg = trimTexSpace(source.substring(argStart, p))
                    if (rawArg.isNotEmpty()) {
                        hasIncludeDirective = true
                        directives.add(TexDirectiveToken(TexDirectiveKind.INCLUDE, i, p, rawArg))
                        i = p
                        continue
                    }
                }
            }
            "bibliography", "addbibresource" -> {
                val afterOpt = skipOptionalBrackets(source, cmdEnd)
                val grp = readBracedArg(source, afterOpt)
                if (grp != null && grp.arg.isNotEmpty()) {
                    directives.add(
                        TexDirectiveToken(
                            if (cmd == "bibliography") TexDirectiveKind.BIBLIOGRAPHY else TexDirectiveKind.ADDBIBRESOURCE,
                            i,
                            grp.end,
                            grp.arg,
                        ),
                    )
                    i = grp.end
                    continue
                }
            }
        }

        i = cmdEnd
    }

    return ScannedTexFile(directives, hasDocumentClass, hasBeginDocument, hasIncludeDirective)
}

fun findMainTexFile(filesInput: Map<String, String>): MainTexResolution {
    val files = toNormalizedFileMap(filesInput)
    val candidates = ArrayList<String>()

    for ((path, content) in files) {
        if (!asciiLowerIngest(path).endsWith(".tex")) continue
        val scanned = scanTexFileDirectives(content)
        if (scanned.hasDocumentClass && scanned.hasBeginDocument) {
            candidates.add(path)
        }
    }

    candidates.sortWith { a, b ->
        val aLower = asciiLowerIngest(a)
        val bLower = asciiLowerIngest(b)
        val aRootMain = when {
            aLower == "main.tex" -> 0
            aLower.endsWith("/main.tex") -> 1
            else -> 2
        }
        val bRootMain = when {
            bLower == "main.tex" -> 0
            bLower.endsWith("/main.tex") -> 1
            else -> 2
        }
        if (aRootMain != bRootMain) return@sortWith aRootMain - bRootMain
        val lenDiff = (files[b]?.length ?: 0) - (files[a]?.length ?: 0)
        if (lenDiff != 0) return@sortWith lenDiff
        compareCodeUnits(a, b)
    }

    if (candidates.isEmpty()) {
        return MainTexResolution(
            ok = false,
            mainFile = null,
            candidates = emptyList(),
            errorCode = IngestionErrorCode.NO_MAIN_FILE,
            errorMessage = IngestionCopy.NO_MAIN_FILE,
        )
    }

    return MainTexResolution(
        ok = true,
        mainFile = candidates[0],
        candidates = candidates,
        errorCode = null,
        errorMessage = null,
    )
}

private fun computeLineStarts(text: String): List<Int> {
    val starts = ArrayList<Int>()
    starts.add(0)
    for (i in 0 until text.length) {
        if (text[i].code == 10) starts.add(i + 1)
    }
    return starts
}

internal fun resolveRelativeTexPath(baseFile: String, targetRaw: String, defaultExt: String): String? {
    var cleanTarget = trimTexSpace(targetRaw).split('\\').joinToString("/")
    if (cleanTarget.isEmpty()) return null
    while (cleanTarget.startsWith("./")) cleanTarget = cleanTarget.substring(2)
    if (cleanTarget.startsWith("/")) return null
    if (cleanTarget.length >= 2 && cleanTarget[1].code == 58) return null

    val hasExt = cleanTarget.contains('.') && cleanTarget.lastIndexOf('.') > cleanTarget.lastIndexOf('/')
    val withExt = if (hasExt) cleanTarget else "$cleanTarget$defaultExt"

    val lastSlash = baseFile.lastIndexOf('/')
    val baseDirParts = if (lastSlash >= 0) {
        baseFile.substring(0, lastSlash).split('/').filter { it.isNotEmpty() }
    } else {
        emptyList()
    }
    val combined = baseDirParts.toMutableList()
    for (part in withExt.split('/')) {
        if (part.isEmpty() || part == ".") continue
        if (part == "..") {
            if (combined.isEmpty()) return null
            combined.removeAt(combined.size - 1)
        } else {
            combined.add(part)
        }
    }
    return if (combined.isNotEmpty()) combined.joinToString("/") else null
}

private fun resolveIncludeCandidate(
    files: Map<String, String>,
    currentFile: String,
    targetRaw: String,
): String? {
    val t = trimTexSpace(targetRaw)
    val withExt = if (asciiLowerIngest(t).endsWith(".tex")) t else "$t.tex"
    val rel = resolveRelativeTexPath(currentFile, targetRaw, ".tex")
    if (rel != null && files.containsKey(rel)) return rel
    val rootRel = normalizeArchivePath(withExt)
    if (rootRel is NormalizePathResult.Ok && files.containsKey(rootRel.path)) return rootRel.path
    return null
}

fun expandLatexProject(input: ExpandLatexProjectInput): ExpandLatexProjectResult {
    val files = toNormalizedFileMap(input.files)
    val report = cloneReport(input.report)
    val scanCache = HashMap<String, ScannedTexFile>()
    val lineStartsCache = HashMap<String, List<Int>>()

    fun getScanned(file: String, content: String): ScannedTexFile {
        return scanCache.getOrPut(file) {
            lineStartsCache[file] = computeLineStarts(content)
            scanTexFileDirectives(content)
        }
    }

    val segments = ArrayList<TexOffsetSegment>()
    val chunks = ArrayList<String>()
    val includedFiles = ArrayList<String>()
    val unexpandedFiles = ArrayList<String>()
    val cyclesDetected = ArrayList<String>()
    val activeStack = HashSet<String>()
    var globalCursor = 0
    var totalExpandedBytes = 0L
    var limitReached: IngestionErrorCode? = null
    var anyIncludeDirective = false

    fun recordUnexpanded(name: String) {
        if (!unexpandedFiles.contains(name)) unexpandedFiles.add(name)
        if (!report.unresolvedInputs.contains(name)) report.unresolvedInputs.add(name)
    }

    fun appendSegment(
        file: String,
        content: String,
        start: Int,
        end: Int,
        onBytesEmitted: (() -> Unit)? = null,
    ): Boolean {
        if (end <= start) return true
        val slice = content.substring(start, end)
        val sliceBytes = utf8ByteLength(slice)
        if (totalExpandedBytes + sliceBytes > MAX_INPUT_EXPANDED_BYTES) {
            limitReached = IngestionErrorCode.INPUT_EXPANSION_LIMIT
            return false
        }
        chunks.add(slice)
        segments.add(
            TexOffsetSegment(
                globalStart = globalCursor,
                globalEnd = globalCursor + slice.length,
                file = file,
                localStart = start,
                localEnd = end,
            ),
        )
        globalCursor += slice.length
        totalExpandedBytes += sliceBytes
        onBytesEmitted?.invoke()
        return true
    }

    fun expandFile(file: String, depth: Int, insertAt: Int? = null): Boolean {
        val content = files[file] ?: return true
        val scanned = getScanned(file, content)
        if (scanned.hasIncludeDirective) anyIncludeDirective = true
        var expandedAnyBytes = false
        val markEmitted = { expandedAnyBytes = true }

        fun recordIncludedIfReached(succeeded: Boolean) {
            if (file == input.mainFile || (!succeeded && !expandedAnyBytes)) return
            if (!includedFiles.contains(file)) {
                val idx = if (insertAt != null && insertAt <= includedFiles.size) insertAt else includedFiles.size
                includedFiles.add(idx, file)
            }
        }

        fun recordRemainingIncludes(startIdx: Int) {
            for (r in startIdx until scanned.directives.size) {
                val rem = scanned.directives[r]
                if (rem.kind != TexDirectiveKind.INCLUDE) continue
                recordUnexpanded(resolveIncludeCandidate(files, file, rem.arg) ?: rem.arg)
            }
        }

        activeStack.add(file)
        var localPos = 0

        for (idx in scanned.directives.indices) {
            val dir = scanned.directives[idx]
            if (dir.kind != TexDirectiveKind.INCLUDE) continue
            if (!appendSegment(file, content, localPos, dir.start, markEmitted)) {
                recordRemainingIncludes(idx)
                recordIncludedIfReached(false)
                activeStack.remove(file)
                return false
            }
            localPos = dir.end

            val resolved = resolveIncludeCandidate(files, file, dir.arg)
            if (resolved == null) {
                recordUnexpanded(dir.arg)
                continue
            }
            if (activeStack.contains(resolved)) {
                if (!cyclesDetected.contains(resolved)) cyclesDetected.add(resolved)
                if (!report.unresolvedInputs.contains(resolved)) report.unresolvedInputs.add(resolved)
                continue
            }
            if (depth + 1 > MAX_INPUT_DEPTH) {
                if (limitReached == null) limitReached = IngestionErrorCode.INPUT_DEPTH_LIMIT
                recordUnexpanded(resolved)
                continue
            }

            val childInsertAt = includedFiles.size
            val cont = expandFile(resolved, depth + 1, childInsertAt)
            if (!cont) {
                recordUnexpanded(resolved)
                recordRemainingIncludes(idx + 1)
                recordIncludedIfReached(false)
                activeStack.remove(file)
                return false
            }
        }

        val tailOk = appendSegment(file, content, localPos, content.length, markEmitted)
        recordIncludedIfReached(tailOk)
        activeStack.remove(file)
        return tailOk
    }

    if (files.containsKey(input.mainFile)) {
        expandFile(input.mainFile, 0)
    }

    val isMultiFile = (input.isArchive == true) || includedFiles.isNotEmpty() || anyIncludeDirective
    return ExpandLatexProjectResult(
        expandedText = chunks.joinToString(""),
        expandedBytes = totalExpandedBytes,
        mainFile = input.mainFile,
        includedFiles = includedFiles,
        offsetMap = TexOffsetMap(segments, lineStartsCache),
        documentKind = if (isMultiFile) "multi_file" else "single_file",
        editable = !isMultiFile,
        limitReached = limitReached,
        limitMessage = if (limitReached == IngestionErrorCode.INPUT_EXPANSION_LIMIT) IngestionCopy.INPUT_EXPANSION_LIMIT else null,
        unexpandedFiles = unexpandedFiles,
        cyclesDetected = cyclesDetected,
        report = report,
    )
}

private fun findLineAndColumn(lineStarts: List<Int>, localOffset: Int): Pair<Int, Int> {
    var lo = 0
    var hi = lineStarts.size - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lineStarts[mid] <= localOffset) lo = mid + 1 else hi = mid - 1
    }
    val lineIdx = maxOf(0, hi)
    return (lineIdx + 1) to (localOffset - lineStarts[lineIdx] + 1)
}

fun globalToFileLine(map: TexOffsetMap, globalOffset: Int): FileLinePosition? {
    val segs = map.segments
    if (segs.isEmpty() || globalOffset < 0) return null
    var lo = 0
    var hi = segs.size - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val seg = segs[mid]
        when {
            globalOffset < seg.globalStart -> hi = mid - 1
            globalOffset >= seg.globalEnd -> lo = mid + 1
            else -> {
                val localOffset = seg.localStart + (globalOffset - seg.globalStart)
                val starts = map.fileLineStarts[seg.file] ?: listOf(0)
                val (line, col) = findLineAndColumn(starts, localOffset)
                return FileLinePosition(seg.file, line, col, localOffset)
            }
        }
    }
    val last = segs[segs.size - 1]
    if (globalOffset == last.globalEnd) {
        val localOffset = last.localEnd
        val starts = map.fileLineStarts[last.file] ?: listOf(0)
        val (line, col) = findLineAndColumn(starts, localOffset)
        return FileLinePosition(last.file, line, col, localOffset)
    }
    return null
}

fun fileOffsetToGlobal(map: TexOffsetMap, file: String, localOffset: Int): List<Int> {
    val out = ArrayList<Int>()
    for (seg in map.segments) {
        if (seg.file == file && localOffset >= seg.localStart && localOffset < seg.localEnd) {
            out.add(seg.globalStart + (localOffset - seg.localStart))
        }
    }
    return out
}

fun fileLineToGlobal(map: TexOffsetMap, file: String, line: Int, column: Int = 1): List<Int> {
    val starts = map.fileLineStarts[file] ?: return emptyList()
    if (line < 1 || line > starts.size) return emptyList()
    val lineStart = starts[line - 1]
    val localOffset = lineStart + maxOf(0, column - 1)
    return fileOffsetToGlobal(map, file, localOffset)
}

fun discoverBibFiles(
    expandedText: String,
    availableFiles: List<String>,
    mainFile: String? = null,
): List<String> {
    val scanned = scanTexFileDirectives(expandedText)
    val declaredNames = ArrayList<String>()

    for (dir in scanned.directives) {
        if (dir.kind == TexDirectiveKind.BIBLIOGRAPHY) {
            for (p in dir.arg.split(',')) {
                val t = trimTexSpace(p)
                if (t.isEmpty()) continue
                val withExt = if (asciiLowerIngest(t).endsWith(".bib")) t else "$t.bib"
                if (!declaredNames.contains(withExt)) declaredNames.add(withExt)
            }
        } else if (dir.kind == TexDirectiveKind.ADDBIBRESOURCE) {
            val t = trimTexSpace(dir.arg)
            if (t.isNotEmpty()) {
                val withExt = if (asciiLowerIngest(t).endsWith(".bib")) t else "$t.bib"
                if (!declaredNames.contains(withExt)) declaredNames.add(withExt)
            }
        }
    }

    val allBibs = availableFiles.filter { asciiLowerIngest(it).endsWith(".bib") }.sortedWith(::compareCodeUnits)
    if (declaredNames.isEmpty()) return allBibs

    val matched = ArrayList<String>()
    for (decl in declaredNames) {
        val declNorm = if (mainFile != null) resolveRelativeTexPath(mainFile, decl, ".bib") else null
        val declLower = normLower(decl)
        var found: String? = null
        if (declNorm != null) {
            val declNormLower = normLower(declNorm)
            found = allBibs.firstOrNull { f -> f == declNorm || normLower(f) == declNormLower }
        }
        if (found == null) {
            found = allBibs.firstOrNull { f ->
                f == decl || normLower(f) == declLower || normLower(f).endsWith("/$declLower")
            }
        }
        if (found != null && !matched.contains(found)) {
            matched.add(found)
        }
    }
    return matched
}

fun ingestLatexProject(input: IngestLatexProjectInput): IngestLatexProjectResult {
    val files = toNormalizedFileMap(input.files)
    val baseReport = cloneReport(input.report)
    if (baseReport.filesRead == 0) baseReport.filesRead = files.size

    var mainFile = input.mainFile
    val mainCandidates: List<String>
    if (mainFile == null) {
        val resolvedMain = findMainTexFile(files)
        if (!resolvedMain.ok || resolvedMain.mainFile == null) {
            return IngestLatexProjectResult(
                ok = false,
                errorCode = IngestionErrorCode.NO_MAIN_FILE,
                errorMessage = resolvedMain.errorMessage ?: IngestionCopy.NO_MAIN_FILE,
                mainCandidates = resolvedMain.candidates,
                expansion = null,
                bibFilesUsed = emptyList(),
                bibStyle = null,
                bibRecords = emptyList(),
                bibliographyEntries = emptyList(),
                bibWarnings = emptyList(),
                skippedBibEntries = 0,
                report = baseReport,
            )
        }
        mainFile = resolvedMain.mainFile
        mainCandidates = resolvedMain.candidates
    } else {
        mainCandidates = listOf(mainFile)
    }

    val expansion = expandLatexProject(
        ExpandLatexProjectInput(
            mainFile = mainFile,
            files = files,
            isArchive = input.isArchive,
            report = baseReport,
        ),
    )

    val availablePaths = files.keys.sortedWith(::compareCodeUnits)
    val bibFilesUsed = discoverBibFiles(expansion.expandedText, availablePaths, mainFile)
    val rawRecords = ArrayList<IngestedBibRecord>()
    val bibWarnings = ArrayList<String>()
    var skippedBibEntries = 0

    if (bibFilesUsed.isNotEmpty()) {
        for (bibPath in bibFilesUsed) {
            val bibText = files[bibPath] ?: continue
            val parsed = parseBibTex(bibText)
            rawRecords.addAll(parsed.records)
            bibWarnings.addAll(parsed.warnings)
            skippedBibEntries += parsed.skippedEntries
        }
    } else {
        val fromExpanded = parseBibItems(expansion.expandedText)
        if (fromExpanded.records.isNotEmpty()) {
            rawRecords.addAll(fromExpanded.records)
            bibWarnings.addAll(fromExpanded.warnings)
            skippedBibEntries += fromExpanded.skippedEntries
        } else {
            val bblPaths = availablePaths.filter { asciiLowerIngest(it).endsWith(".bbl") }
            for (bblPath in bblPaths) {
                val bblText = files[bblPath] ?: continue
                val parsedBbl = parseBibItems(bblText)
                rawRecords.addAll(parsedBbl.records)
                bibWarnings.addAll(parsedBbl.warnings)
                skippedBibEntries += parsedBbl.skippedEntries
            }
        }
    }

    val deduped = deduplicateBibRecords(rawRecords)
    val bibStyle = extractLatexBibStyle(expansion.expandedText)

    return IngestLatexProjectResult(
        ok = true,
        errorCode = null,
        errorMessage = null,
        mainCandidates = mainCandidates,
        expansion = expansion,
        bibFilesUsed = bibFilesUsed,
        bibStyle = bibStyle,
        bibRecords = deduped.records,
        bibliographyEntries = toBibliographyEntries(deduped.records),
        bibWarnings = bibWarnings,
        skippedBibEntries = skippedBibEntries,
        report = expansion.report,
    )
}
