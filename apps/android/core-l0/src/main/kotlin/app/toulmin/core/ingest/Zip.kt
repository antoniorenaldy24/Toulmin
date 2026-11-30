package app.toulmin.core.ingest

import app.toulmin.core.ImportQualityReport
import app.toulmin.core.SkippedFileRecord
import app.toulmin.core.compareCodeUnits
import app.toulmin.core.trimSpace

const val MAX_ARCHIVE_BYTES: Long = 200L * 1024L * 1024L
const val MAX_ARCHIVE_ENTRIES: Int = 5_000
const val MAX_ENTRY_DECOMPRESSED_BYTES: Long = 20L * 1024L * 1024L
const val MAX_COMPRESSION_RATIO: Double = 100.0
const val MAX_TOTAL_DECOMPRESSED_BYTES: Long = 50L * 1024L * 1024L
const val MAX_INPUT_DEPTH: Int = 10
const val MAX_INPUT_EXPANDED_BYTES: Long = 2L * 1024L * 1024L

val ALLOWED_TEXT_EXTENSIONS: List<String> = listOf(".tex", ".bib", ".bbl", ".md", ".txt")
val DOCX_XML_ALLOWLIST: List<String> = listOf("word/document.xml", "word/footnotes.xml")

enum class IngestionErrorCode(val wireName: String) {
    ARCHIVE_TOO_LARGE("ARCHIVE_TOO_LARGE"),
    TOO_MANY_ENTRIES("TOO_MANY_ENTRIES"),
    ENTRY_TOO_LARGE("ENTRY_TOO_LARGE"),
    COMPRESSION_RATIO_EXCEEDED("COMPRESSION_RATIO_EXCEEDED"),
    TOTAL_TEXT_LIMIT_EXCEEDED("TOTAL_TEXT_LIMIT_EXCEEDED"),
    PATH_TRAVERSAL("PATH_TRAVERSAL"),
    NON_TEXT_ENTRY("NON_TEXT_ENTRY"),
    INPUT_EXPANSION_LIMIT("INPUT_EXPANSION_LIMIT"),
    INPUT_DEPTH_LIMIT("INPUT_DEPTH_LIMIT"),
    NO_MAIN_FILE("NO_MAIN_FILE"),
    UNSUPPORTED_FILE("UNSUPPORTED_FILE"),
}

object IngestionCopy {
    const val ARCHIVE_OVER_200MB =
        "This archive is larger than 200 MB. Remove images or build files and try again."
    const val TOO_MANY_ENTRIES = "This archive has too many files."
    const val ARCHIVE_TOO_LARGE_GENERIC = "This archive is too large or too compressed to import safely."
    const val INPUT_EXPANSION_LIMIT =
        "The included files expand to more than 2 MB of text. Import the chapter you are working on."
    const val NO_MAIN_FILE =
        "No main .tex file found (it needs \\documentclass and \\begin{document}). Pick one:"
    const val UNSUPPORTED_FILE =
        "Toulmin can import LaTeX projects (.zip), .tex with .bib, .md and .docx files."
}

data class ArchiveEntryViolation(
    val file: String,
    val reason: IngestionErrorCode,
)

class ArchiveEntryInput(
    val path: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val isDirectory: Boolean? = null,
    val readText: (() -> String)? = null,
    val readBytes: (() -> ByteArray)? = null,
)

enum class ArchiveMode {
    LATEX_ARCHIVE,
    DOCX,
}

data class IngestArchiveOptions(
    val archiveBytes: Long,
    val entries: List<ArchiveEntryInput>,
    val mode: ArchiveMode = ArchiveMode.LATEX_ARCHIVE,
    val report: ImportQualityReport? = null,
)

data class ArchiveIngestionResult(
    val ok: Boolean,
    val errorCode: IngestionErrorCode?,
    val errorMessage: String?,
    val files: Map<String, String>,
    val orderedPaths: List<String>,
    val totalDecompressedBytes: Long,
    val violations: List<ArchiveEntryViolation>,
    val report: ImportQualityReport,
)

sealed class NormalizePathResult {
    data class Ok(val path: String) : NormalizePathResult()
    data class Err(val reason: IngestionErrorCode = IngestionErrorCode.PATH_TRAVERSAL) : NormalizePathResult()
}

internal fun asciiLowerIngest(text: String): String {
    val sb = StringBuilder(text.length)
    for (i in 0 until text.length) {
        val cu = text[i].code
        if (cu in 65..90) {
            sb.append((cu + 32).toChar())
        } else {
            sb.append(text[i])
        }
    }
    return sb.toString()
}

internal fun asciiUpperIngest(text: String): String {
    val sb = StringBuilder(text.length)
    for (i in 0 until text.length) {
        val cu = text[i].code
        if (cu in 97..122) {
            sb.append((cu - 32).toChar())
        } else {
            sb.append(text[i])
        }
    }
    return sb.toString()
}

internal fun cloneReport(src: ImportQualityReport?): ImportQualityReport {
    if (src == null) return ImportQualityReport()
    return ImportQualityReport(
        filesRead = src.filesRead,
        filesSkipped = src.filesSkipped,
        skippedFiles = src.skippedFiles.mapTo(mutableListOf()) { SkippedFileRecord(it.file, it.reason) },
        unresolvedInputs = src.unresolvedInputs.toMutableList(),
        macrosNotExpanded = src.macrosNotExpanded.toMutableList(),
        unregisteredCommands = src.unregisteredCommands.toMutableList(),
        unknownEnvironments = src.unknownEnvironments.toMutableList(),
        tablesParsed = src.tablesParsed,
        mathRegions = src.mathRegions.copy(),
        footnotes = src.footnotes,
        parseTimeouts = src.parseTimeouts.toMutableList(),
        unresolvedKeys = src.unresolvedKeys.toMutableList(),
        possibleCitations = src.possibleCitations.toMutableList(),
    )
}

fun utf8Decode(bytes: ByteArray): String {
    val n = bytes.size
    var i = if (
        n >= 3 &&
        (bytes[0].toInt() and 0xFF) == 0xEF &&
        (bytes[1].toInt() and 0xFF) == 0xBB &&
        (bytes[2].toInt() and 0xFF) == 0xBF
    ) {
        3
    } else {
        0
    }
    val out = StringBuilder(n)
    while (i < n) {
        val b0 = bytes[i].toInt() and 0xFF
        if (b0 <= 0x7F) {
            out.append(b0.toChar())
            i += 1
        } else if (b0 in 0xC2..0xDF && i + 1 < n) {
            val b1 = bytes[i + 1].toInt() and 0xFF
            if ((b1 and 0xC0) == 0x80) {
                val cp = ((b0 and 0x1F) shl 6) or (b1 and 0x3F)
                out.append(cp.toChar())
                i += 2
            } else {
                out.append('\uFFFD')
                i += 1
            }
        } else if (b0 in 0xE0..0xEF && i + 2 < n) {
            val b1 = bytes[i + 1].toInt() and 0xFF
            val b2 = bytes[i + 2].toInt() and 0xFF
            val validLead = when (b0) {
                0xE0 -> b1 in 0xA0..0xBF
                0xED -> b1 in 0x80..0x9F
                else -> (b1 and 0xC0) == 0x80
            } && (b2 and 0xC0) == 0x80
            if (validLead) {
                val cp = ((b0 and 0x0F) shl 12) or ((b1 and 0x3F) shl 6) or (b2 and 0x3F)
                out.append(cp.toChar())
                i += 3
            } else {
                out.append('\uFFFD')
                i += 1
            }
        } else if (b0 in 0xF0..0xF4 && i + 3 < n) {
            val b1 = bytes[i + 1].toInt() and 0xFF
            val b2 = bytes[i + 2].toInt() and 0xFF
            val b3 = bytes[i + 3].toInt() and 0xFF
            val validLead = when (b0) {
                0xF0 -> b1 in 0x90..0xBF
                0xF4 -> b1 in 0x80..0x8F
                else -> (b1 and 0xC0) == 0x80
            } && (b2 and 0xC0) == 0x80 && (b3 and 0xC0) == 0x80
            if (validLead) {
                val cp = ((b0 and 0x07) shl 18) or ((b1 and 0x3F) shl 12) or ((b2 and 0x3F) shl 6) or (b3 and 0x3F)
                val adj = cp - 0x10000
                out.append((0xD800 + (adj ushr 10)).toChar())
                out.append((0xDC00 + (adj and 0x3FF)).toChar())
                i += 4
            } else {
                out.append('\uFFFD')
                i += 1
            }
        } else {
            out.append('\uFFFD')
            i += 1
        }
    }
    return out.toString()
}

fun utf8ByteLength(text: String): Long {
    var bytes = 0L
    var i = 0
    while (i < text.length) {
        val c = text[i].code
        if (c <= 0x7F) {
            bytes += 1L
        } else if (c <= 0x7FF) {
            bytes += 2L
        } else if (c in 0xD800..0xDBFF && i + 1 < text.length) {
            val next = text[i + 1].code
            if (next in 0xDC00..0xDFFF) {
                bytes += 4L
                i += 1
            } else {
                bytes += 3L
            }
        } else {
            bytes += 3L
        }
        i += 1
    }
    return bytes
}

fun normalizeArchivePath(rawPath: String): NormalizePathResult {
    val trimmed = trimSpace(rawPath)
    if (trimmed.isEmpty()) return NormalizePathResult.Err()
    for (i in 0 until trimmed.length) {
        val cu = trimmed[i].code
        if (cu < 0x20 || cu == 0x7F) {
            return NormalizePathResult.Err()
        }
    }

    var s = trimmed.split('\\').joinToString("/")
    while (s.startsWith("./")) {
        s = s.substring(2)
    }
    if (s.isEmpty() || s.startsWith("/") || s.endsWith("/")) {
        return NormalizePathResult.Err()
    }
    if (s.length >= 2 && s[1].code == 58) {
        val c0 = s[0].code
        if (c0 in 65..90 || c0 in 97..122) {
            return NormalizePathResult.Err()
        }
    }

    val segments = s.split('/')
    val clean = ArrayList<String>(segments.size)
    for (seg in segments) {
        if (seg.isEmpty() || seg == "." || seg == "..") {
            return NormalizePathResult.Err()
        }
        clean.add(seg)
    }
    return NormalizePathResult.Ok(clean.joinToString("/"))
}

private fun hasUnsafePathToken(rawPath: String): Boolean {
    val s = rawPath.split('\\').joinToString("/")
    if (s.startsWith("/")) return true
    for (seg in s.split('/')) {
        if (seg == "..") return true
    }
    return false
}

fun isAllowedTextSourcePath(normalizedPath: String): Boolean {
    val lower = asciiLowerIngest(normalizedPath)
    for (ext in ALLOWED_TEXT_EXTENSIONS) {
        if (lower.endsWith(ext) && lower.length > ext.length) {
            return true
        }
    }
    return false
}

fun isAllowedDocxXmlPath(normalizedPath: String): Boolean =
    DOCX_XML_ALLOWLIST.contains(asciiLowerIngest(normalizedPath))

private fun compressionRatioExceeds(uncompressedSize: Long, compressedSize: Long): Boolean {
    if (uncompressedSize < 0L || compressedSize < 0L) return true
    if (uncompressedSize == 0L) return false
    if (compressedSize == 0L) return true
    return uncompressedSize.toDouble() / compressedSize.toDouble() > MAX_COMPRESSION_RATIO
}

fun ingestArchiveEntries(input: IngestArchiveOptions): ArchiveIngestionResult {
    val report = cloneReport(input.report)
    val files = LinkedHashMap<String, String>()
    val orderedPaths = ArrayList<String>()
    val violations = ArrayList<ArchiveEntryViolation>()

    if (input.archiveBytes > MAX_ARCHIVE_BYTES) {
        return ArchiveIngestionResult(
            ok = false,
            errorCode = IngestionErrorCode.ARCHIVE_TOO_LARGE,
            errorMessage = IngestionCopy.ARCHIVE_OVER_200MB,
            files = files,
            orderedPaths = orderedPaths,
            totalDecompressedBytes = 0L,
            violations = listOf(ArchiveEntryViolation("<archive>", IngestionErrorCode.ARCHIVE_TOO_LARGE)),
            report = report,
        )
    }

    if (input.entries.size > MAX_ARCHIVE_ENTRIES) {
        return ArchiveIngestionResult(
            ok = false,
            errorCode = IngestionErrorCode.TOO_MANY_ENTRIES,
            errorMessage = IngestionCopy.TOO_MANY_ENTRIES,
            files = files,
            orderedPaths = orderedPaths,
            totalDecompressedBytes = 0L,
            violations = listOf(ArchiveEntryViolation("<archive>", IngestionErrorCode.TOO_MANY_ENTRIES)),
            report = report,
        )
    }

    var totalDecompressedBytes = 0L

    fun recordSkip(file: String, reason: IngestionErrorCode) {
        violations.add(ArchiveEntryViolation(file, reason))
        report.filesSkipped += 1
        report.skippedFiles.add(SkippedFileRecord(file, reason.wireName))
    }

    for (entry in input.entries) {
        val rawTrimmed = trimSpace(entry.path)
        if (hasUnsafePathToken(rawTrimmed)) {
            recordSkip(entry.path, IngestionErrorCode.PATH_TRAVERSAL)
            continue
        }
        if (entry.isDirectory == true || rawTrimmed.endsWith("/") || rawTrimmed.endsWith("\\")) {
            continue
        }

        val normPath = normalizeArchivePath(entry.path)
        if (normPath !is NormalizePathResult.Ok) {
            recordSkip(entry.path, IngestionErrorCode.PATH_TRAVERSAL)
            continue
        }
        val cleanPath = normPath.path
        val allowed = if (input.mode == ArchiveMode.DOCX) {
            isAllowedDocxXmlPath(cleanPath)
        } else {
            isAllowedTextSourcePath(cleanPath)
        }
        if (!allowed) {
            recordSkip(cleanPath, IngestionErrorCode.NON_TEXT_ENTRY)
            continue
        }

        if (entry.uncompressedSize > MAX_ENTRY_DECOMPRESSED_BYTES) {
            recordSkip(cleanPath, IngestionErrorCode.ENTRY_TOO_LARGE)
            continue
        }
        if (compressionRatioExceeds(entry.uncompressedSize, entry.compressedSize)) {
            recordSkip(cleanPath, IngestionErrorCode.COMPRESSION_RATIO_EXCEEDED)
            continue
        }
        if (totalDecompressedBytes + entry.uncompressedSize > MAX_TOTAL_DECOMPRESSED_BYTES) {
            recordSkip(cleanPath, IngestionErrorCode.TOTAL_TEXT_LIMIT_EXCEEDED)
            return ArchiveIngestionResult(
                ok = false,
                errorCode = IngestionErrorCode.TOTAL_TEXT_LIMIT_EXCEEDED,
                errorMessage = IngestionCopy.ARCHIVE_TOO_LARGE_GENERIC,
                files = files,
                orderedPaths = orderedPaths.sortedWith(::compareCodeUnits),
                totalDecompressedBytes = totalDecompressedBytes,
                violations = violations,
                report = report,
            )
        }

        var text: String? = null
        var actualByteLen = entry.uncompressedSize
        if (entry.readBytes != null) {
            val rawBytes = entry.readBytes.invoke()
            actualByteLen = rawBytes.size.toLong()
            if (actualByteLen > MAX_ENTRY_DECOMPRESSED_BYTES) {
                recordSkip(cleanPath, IngestionErrorCode.ENTRY_TOO_LARGE)
                continue
            }
            if (compressionRatioExceeds(actualByteLen, entry.compressedSize)) {
                recordSkip(cleanPath, IngestionErrorCode.COMPRESSION_RATIO_EXCEEDED)
                continue
            }
            if (totalDecompressedBytes + actualByteLen > MAX_TOTAL_DECOMPRESSED_BYTES) {
                recordSkip(cleanPath, IngestionErrorCode.TOTAL_TEXT_LIMIT_EXCEEDED)
                return ArchiveIngestionResult(
                    ok = false,
                    errorCode = IngestionErrorCode.TOTAL_TEXT_LIMIT_EXCEEDED,
                    errorMessage = IngestionCopy.ARCHIVE_TOO_LARGE_GENERIC,
                    files = files,
                    orderedPaths = orderedPaths.sortedWith(::compareCodeUnits),
                    totalDecompressedBytes = totalDecompressedBytes,
                    violations = violations,
                    report = report,
                )
            }
            text = utf8Decode(rawBytes)
        } else if (entry.readText != null) {
            text = entry.readText.invoke()
            actualByteLen = utf8ByteLength(text)
            if (actualByteLen > MAX_ENTRY_DECOMPRESSED_BYTES) {
                recordSkip(cleanPath, IngestionErrorCode.ENTRY_TOO_LARGE)
                continue
            }
            if (compressionRatioExceeds(actualByteLen, entry.compressedSize)) {
                recordSkip(cleanPath, IngestionErrorCode.COMPRESSION_RATIO_EXCEEDED)
                continue
            }
            if (totalDecompressedBytes + actualByteLen > MAX_TOTAL_DECOMPRESSED_BYTES) {
                recordSkip(cleanPath, IngestionErrorCode.TOTAL_TEXT_LIMIT_EXCEEDED)
                return ArchiveIngestionResult(
                    ok = false,
                    errorCode = IngestionErrorCode.TOTAL_TEXT_LIMIT_EXCEEDED,
                    errorMessage = IngestionCopy.ARCHIVE_TOO_LARGE_GENERIC,
                    files = files,
                    orderedPaths = orderedPaths.sortedWith(::compareCodeUnits),
                    totalDecompressedBytes = totalDecompressedBytes,
                    violations = violations,
                    report = report,
                )
            }
        }

        if (text == null) {
            recordSkip(cleanPath, IngestionErrorCode.UNSUPPORTED_FILE)
            continue
        }

        if (!files.containsKey(cleanPath)) {
            orderedPaths.add(cleanPath)
            report.filesRead += 1
        }
        files[cleanPath] = text
        totalDecompressedBytes += actualByteLen
    }

    orderedPaths.sortWith(::compareCodeUnits)

    return ArchiveIngestionResult(
        ok = true,
        errorCode = null,
        errorMessage = null,
        files = files,
        orderedPaths = orderedPaths,
        totalDecompressedBytes = totalDecompressedBytes,
        violations = violations,
        report = report,
    )
}
