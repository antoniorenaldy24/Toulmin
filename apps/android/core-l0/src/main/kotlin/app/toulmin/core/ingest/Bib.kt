package app.toulmin.core.ingest

import app.toulmin.core.BibliographyEntry
import app.toulmin.core.PreMaskOptions
import app.toulmin.core.SURNAME_PARTICLES
import app.toulmin.core.SourceFormat
import app.toulmin.core.compareCodeUnits
import app.toulmin.core.norm
import app.toulmin.core.normLower
import app.toulmin.core.preMask
import app.toulmin.core.sha256hex
import app.toulmin.core.trimSpace
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class BibSourceFormat(val wireName: String) {
    BIBTEX("bibtex"),
    RIS("ris"),
    CSL_JSON("csl_json"),
    BIBITEM("bibitem"),
    RAW_TEXT("raw_text"),
    DOCX_FIELD("docx_field"),
}

data class ParsedAuthor(
    val family: String,
    val given: String? = null,
    val literal: String? = null,
    val isCorporate: Boolean = false,
)

data class IngestedBibRecord(
    val refId: String,
    val key: String,
    val aliases: List<String>,
    val sourceFormat: BibSourceFormat,
    val entryType: String,
    val orderIndex: Int? = null,
    val doi: String? = null,
    val pmcid: String? = null,
    val arxivId: String? = null,
    val title: String,
    val authors: List<ParsedAuthor>,
    val firstAuthorFamily: String? = null,
    val corporateAuthor: String? = null,
    val shortauthor: String? = null,
    val shorthand: String? = null,
    val year: String? = null,
    val venue: String? = null,
    val raw: String? = null,
)

data class BibParseResult(
    val records: List<IngestedBibRecord>,
    val skippedEntries: Int,
    val warnings: List<String>,
    val duplicateKeys: List<String>,
)

data class DeduplicateBibResult(
    val records: List<IngestedBibRecord>,
    val duplicateCount: Int,
    val duplicateKeys: List<String>,
)

internal fun isAsciiDigitCp(cu: Int): Boolean = cu in 48..57

internal fun isAsciiLetterCp(cu: Int): Boolean = cu in 65..90 || cu in 97..122

internal fun isBibWhitespaceCp(cu: Int): Boolean =
    cu == 32 || cu == 9 || cu == 10 || cu == 13 || cu == 12 || cu == 160

private fun isDisallowedDoiCp(c: Int): Boolean {
    if (c <= 0x20 || c in 0x7F..0x9F) return true
    if (
        c == 0x00A0 ||
        c == 0x1680 ||
        c in 0x2000..0x200A ||
        c == 0x2028 ||
        c == 0x2029 ||
        c == 0x202F ||
        c == 0x205F ||
        c == 0x3000 ||
        c == 0xFEFF
    ) {
        return true
    }
    return false
}

fun isValidDoi(value: String): Boolean {
    if (!value.startsWith("10.")) return false
    val slashIdx = value.indexOf('/', 3)
    if (slashIdx == -1) return false
    val registrantLen = slashIdx - 3
    if (registrantLen < 4 || registrantLen > 9) return false
    for (i in 3 until slashIdx) {
        if (!isAsciiDigitCp(value[i].code)) return false
    }
    val suffix = value.substring(slashIdx + 1)
    if (suffix.isEmpty() || suffix.length > 300) return false
    var i = 0
    while (i < suffix.length) {
        val c = suffix[i].code
        if (isDisallowedDoiCp(c)) return false
        if (c in 0xD800..0xDBFF) {
            if (i + 1 >= suffix.length) return false
            val next = suffix[i + 1].code
            if (next !in 0xDC00..0xDFFF) return false
            i += 1
        } else if (c in 0xDC00..0xDFFF) {
            return false
        }
        i += 1
    }
    return true
}

fun isValidPmcid(value: String): Boolean {
    if (!value.startsWith("PMC")) return false
    val digits = value.substring(3)
    if (digits.isEmpty() || digits.length > 10) return false
    for (i in 0 until digits.length) {
        if (!isAsciiDigitCp(digits[i].code)) return false
    }
    return true
}

private fun parseOptionalVersionSuffix(s: String): Int {
    val vIdx = s.lastIndexOf('v')
    if (vIdx == -1) return s.length
    if (vIdx == s.length - 1) return -1
    for (i in (vIdx + 1) until s.length) {
        if (!isAsciiDigitCp(s[i].code)) return -1
    }
    return vIdx
}

fun isValidArxivId(value: String): Boolean {
    val slashIdx = value.indexOf('/')
    if (slashIdx == -1) {
        val baseEnd = parseOptionalVersionSuffix(value)
        if (baseEnd <= 0) return false
        val base = value.substring(0, baseEnd)
        if (base.length != 10 || base[4] != '.') return false
        for (i in 0 until 10) {
            if (i == 4) continue
            if (!isAsciiDigitCp(base[i].code)) return false
        }
        return true
    }
    val archivePart = value.substring(0, slashIdx)
    val idAndVer = value.substring(slashIdx + 1)
    val numEnd = parseOptionalVersionSuffix(idAndVer)
    if (numEnd != 7) return false
    val numPart = idAndVer.substring(0, numEnd)
    for (i in 0 until 7) {
        if (!isAsciiDigitCp(numPart[i].code)) return false
    }
    val dotIdx = archivePart.indexOf('.')
    if (dotIdx == -1) {
        if (archivePart.isEmpty()) return false
        for (i in 0 until archivePart.length) {
            val c = archivePart[i].code
            if (c !in 97..122 && c != 0x2D) return false
        }
        return true
    }
    val main = archivePart.substring(0, dotIdx)
    val sub = archivePart.substring(dotIdx + 1)
    if (main.isEmpty() || sub.length != 2) return false
    for (i in 0 until main.length) {
        val c = main[i].code
        if (c !in 97..122 && c != 0x2D) return false
    }
    return isAsciiLetterCp(sub[0].code) && isAsciiLetterCp(sub[1].code)
}

internal fun trimBibSpace(s: String): String {
    var start = 0
    var end = s.length
    while (start < end && isBibWhitespaceCp(s[start].code)) start += 1
    while (end > start && isBibWhitespaceCp(s[end - 1].code)) end -= 1
    return s.substring(start, end)
}

internal fun collapseBibSpaces(text: String): String {
    val sb = StringBuilder(text.length)
    var prevSpace = true
    for (i in 0 until text.length) {
        val cu = text[i].code
        if (isBibWhitespaceCp(cu)) {
            if (!prevSpace) {
                sb.append(' ')
                prevSpace = true
            }
        } else {
            sb.append(text[i])
            prevSpace = false
        }
    }
    if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
        sb.deleteCharAt(sb.length - 1)
    }
    return sb.toString()
}

private data class UnwrapResult(val text: String, val wasBraced: Boolean)

private fun unwrapSingleOuterBraces(raw: String): UnwrapResult {
    val s = trimBibSpace(raw)
    if (s.length < 2 || s[0].code != 123 || s[s.length - 1].code != 125) {
        return UnwrapResult(s, false)
    }
    var depth = 0
    var i = 0
    while (i < s.length) {
        val ch = s[i].code
        if (ch == 92) {
            i += 2
            continue
        }
        if (ch == 123) {
            depth += 1
        } else if (ch == 125) {
            depth -= 1
            if (depth == 0 && i < s.length - 1) {
                return UnwrapResult(s, false)
            }
        }
        i += 1
    }
    if (depth != 0) return UnwrapResult(s, false)
    return UnwrapResult(s.substring(1, s.length - 1), true)
}

fun normalizeDoiVerbatim(raw: String): String? {
    var s = trimBibSpace(unwrapSingleOuterBraces(trimBibSpace(raw)).text)
    if (s.isEmpty()) return null
    val lower = asciiLowerIngest(s)
    val prefixes = listOf(
        "https://doi.org/",
        "http://doi.org/",
        "https://dx.doi.org/",
        "http://dx.doi.org/",
        "doi.org/",
        "dx.doi.org/",
        "doi:",
    )
    for (p in prefixes) {
        if (lower.startsWith(p)) {
            s = trimBibSpace(s.substring(p.length))
            break
        }
    }
    return if (isValidDoi(s)) s else null
}

fun normalizePmcid(raw: String): String? {
    var s = trimBibSpace(unwrapSingleOuterBraces(trimBibSpace(raw)).text)
    if (s.isEmpty()) return null
    val lower = asciiLowerIngest(s)
    val urlPrefixes = listOf(
        "https://pmc.ncbi.nlm.nih.gov/articles/",
        "http://pmc.ncbi.nlm.nih.gov/articles/",
        "https://www.ncbi.nlm.nih.gov/pmc/articles/",
        "http://www.ncbi.nlm.nih.gov/pmc/articles/",
    )
    for (p in urlPrefixes) {
        if (lower.startsWith(p)) {
            s = trimBibSpace(s.substring(p.length))
            break
        }
    }
    while (s.endsWith("/")) s = s.substring(0, s.length - 1)
    if (asciiLowerIngest(s).startsWith("pmc")) {
        s = "PMC" + s.substring(3)
    }
    return if (isValidPmcid(s)) s else null
}

fun normalizeArxivId(raw: String): String? {
    var s = trimBibSpace(unwrapSingleOuterBraces(trimBibSpace(raw)).text)
    if (s.isEmpty()) return null
    var lower = asciiLowerIngest(s)
    val prefixes = listOf(
        "https://arxiv.org/abs/",
        "http://arxiv.org/abs/",
        "https://arxiv.org/pdf/",
        "http://arxiv.org/pdf/",
        "arxiv:",
    )
    for (p in prefixes) {
        if (lower.startsWith(p)) {
            s = trimBibSpace(s.substring(p.length))
            lower = asciiLowerIngest(s)
            break
        }
    }
    if (lower.endsWith(".pdf")) {
        s = s.substring(0, s.length - 4)
    }
    return if (isValidArxivId(s)) s else null
}

private val ACCENT_TABLES: Map<String, Map<String, String>> = mapOf(
    "'" to mapOf(
        "A" to "\u00c1", "a" to "\u00e1", "C" to "\u0106", "c" to "\u0107", "E" to "\u00c9", "e" to "\u00e9",
        "I" to "\u00cd", "i" to "\u00ed", "L" to "\u0139", "l" to "\u013a", "N" to "\u0143", "n" to "\u0144",
        "O" to "\u00d3", "o" to "\u00f3", "R" to "\u0154", "r" to "\u0155", "S" to "\u015a", "s" to "\u015b",
        "U" to "\u00da", "u" to "\u00fa", "Y" to "\u00dd", "y" to "\u00fd", "Z" to "\u0179", "z" to "\u017a",
        "\\i" to "\u00ed",
    ),
    "`" to mapOf(
        "A" to "\u00c0", "a" to "\u00e0", "E" to "\u00c8", "e" to "\u00e8", "I" to "\u00cc", "i" to "\u00ec",
        "O" to "\u00d2", "o" to "\u00f2", "U" to "\u00d9", "u" to "\u00f9", "\\i" to "\u00ec",
    ),
    "^" to mapOf(
        "A" to "\u00c2", "a" to "\u00e2", "C" to "\u0108", "c" to "\u0109", "E" to "\u00ca", "e" to "\u00ea",
        "G" to "\u011c", "g" to "\u011d", "H" to "\u0124", "h" to "\u0125", "I" to "\u00ce", "i" to "\u00ee",
        "J" to "\u0134", "j" to "\u0135", "O" to "\u00d4", "o" to "\u00f4", "S" to "\u015c", "s" to "\u015d",
        "U" to "\u00db", "u" to "\u00fb", "W" to "\u0174", "w" to "\u0175", "Y" to "\u0176", "y" to "\u0177",
        "\\i" to "\u00ee", "\\j" to "\u0135",
    ),
    "\"" to mapOf(
        "A" to "\u00c4", "a" to "\u00e4", "E" to "\u00cb", "e" to "\u00eb", "H" to "H\u0308", "h" to "h\u0308",
        "I" to "\u00cf", "i" to "\u00ef", "O" to "\u00d6", "o" to "\u00f6", "U" to "\u00dc", "u" to "\u00fc",
        "W" to "\u1e84", "w" to "\u1e85", "Y" to "\u0178", "y" to "\u00ff", "\\i" to "\u00ef",
    ),
    "~" to mapOf(
        "A" to "\u00c3", "a" to "\u00e3", "I" to "\u0128", "i" to "\u0129", "N" to "\u00d1", "n" to "\u00f1",
        "O" to "\u00d5", "o" to "\u00f5", "U" to "\u0168", "u" to "\u0169", "\\i" to "\u0129",
    ),
    "=" to mapOf(
        "A" to "\u0100", "a" to "\u0101", "E" to "\u0112", "e" to "\u0113", "I" to "\u012a", "i" to "\u012b",
        "O" to "\u014c", "o" to "\u014d", "U" to "\u016a", "u" to "\u016b", "\\i" to "\u012b",
    ),
    "." to mapOf(
        "C" to "\u010a", "c" to "\u010b", "E" to "\u0116", "e" to "\u0117", "G" to "\u0120", "g" to "\u0121",
        "I" to "\u0130", "Z" to "\u017b", "z" to "\u017c",
    ),
    "c" to mapOf("C" to "\u00c7", "c" to "\u00e7", "S" to "\u015e", "s" to "\u015f", "T" to "\u0162", "t" to "\u0163"),
    "v" to mapOf(
        "C" to "\u010c", "c" to "\u010d", "D" to "\u010e", "d" to "\u010f", "E" to "\u011a", "e" to "\u011b",
        "N" to "\u0147", "n" to "\u0148", "R" to "\u0158", "r" to "\u0159", "S" to "\u0160", "s" to "\u0161",
        "T" to "\u0164", "t" to "\u0165", "Z" to "\u017d", "z" to "\u017e",
    ),
    "u" to mapOf("A" to "\u0102", "a" to "\u0103", "E" to "\u0114", "e" to "\u0115", "G" to "\u011e", "g" to "\u011f", "I" to "\u012c", "i" to "\u012d"),
    "H" to mapOf("O" to "\u0150", "o" to "\u0151", "U" to "\u0170", "u" to "\u0171"),
    "r" to mapOf("A" to "\u00c5", "a" to "\u00e5", "U" to "\u016e", "u" to "\u016f"),
    "d" to mapOf("A" to "\u1ea0", "a" to "\u1ea1", "D" to "\u1e0c", "d" to "\u1e0d", "E" to "\u1eb8", "e" to "\u1eb9", "H" to "\u1e24", "h" to "\u1e25", "S" to "\u1e62", "s" to "\u1e63", "T" to "\u1e6c", "t" to "\u1e6d"),
    "k" to mapOf("A" to "\u0104", "a" to "\u0105", "E" to "\u0118", "e" to "\u0119", "I" to "\u012e", "i" to "\u012f", "U" to "\u0172", "u" to "\u0173"),
)

private val SPECIAL_MACROS: Map<String, String> = mapOf(
    "aa" to "\u00e5",
    "AA" to "\u00c5",
    "ae" to "\u00e6",
    "AE" to "\u00c6",
    "oe" to "\u0153",
    "OE" to "\u0152",
    "o" to "\u00f8",
    "O" to "\u00d8",
    "l" to "\u0142",
    "L" to "\u0141",
    "ss" to "\u00df",
    "SS" to "\u1e9e",
    "i" to "i",
    "j" to "j",
    "textendash" to "\u2013",
    "textemdash" to "\u2014",
    "textquotedblleft" to "\u201c",
    "textquotedblright" to "\u201d",
    "textquoteleft" to "\u2018",
    "textquoteright" to "\u2019",
)

private data class BraceGroup(val content: String, val next: Int)

private fun readBalancedBraceGroup(s: String, openIdx: Int): BraceGroup? {
    if (openIdx >= s.length || s[openIdx].code != 123) return null
    var depth = 0
    var i = openIdx
    while (i < s.length) {
        val cu = s[i].code
        if (cu == 92) {
            i += 2
            continue
        }
        if (cu == 123) {
            depth += 1
        } else if (cu == 125) {
            depth -= 1
            if (depth == 0) {
                return BraceGroup(s.substring(openIdx + 1, i), i + 1)
            }
        }
        i += 1
    }
    return null
}

fun decodeLatexBibText(raw: String): String {
    val n = raw.length
    val out = StringBuilder(n)
    var i = 0

    while (i < n) {
        val cu = raw[i].code
        if (cu == 126) {
            out.append(' ')
            i += 1
            continue
        }
        if (cu == 45) {
            if (raw.startsWith("---", i)) {
                out.append('\u2014')
                i += 3
                continue
            }
            if (raw.startsWith("--", i)) {
                out.append('\u2013')
                i += 2
                continue
            }
            out.append('-')
            i += 1
            continue
        }
        if (cu == 123 || cu == 125) {
            i += 1
            continue
        }
        if (cu != 92) {
            out.append(raw[i])
            i += 1
            continue
        }
        if (i + 1 >= n) {
            out.append('\\')
            break
        }
        val ch1 = raw[i + 1]
        if (ch1 == '&' || ch1 == '%' || ch1 == '$' || ch1 == '#' || ch1 == '_' || ch1 == '{' || ch1 == '}') {
            out.append(ch1)
            i += 2
            continue
        }
        val ch1Key = ch1.toString()
        val isPunctAccent =
            ch1 == '\'' || ch1 == '`' || ch1 == '^' || ch1 == '"' || ch1 == '~' || ch1 == '=' || ch1 == '.'
        val punctAccent = if (isPunctAccent) ACCENT_TABLES[ch1Key] else null
        if (punctAccent != null) {
            var argPos = i + 2
            while (argPos < n && raw[argPos].code == 32) argPos += 1
            if (argPos < n && raw[argPos].code == 123) {
                val grp = readBalancedBraceGroup(raw, argPos)
                if (grp != null) {
                    val base = trimBibSpace(grp.content)
                    val mapped = punctAccent[base]
                    if (mapped != null) {
                        out.append(mapped)
                        i = grp.next
                        continue
                    }
                    if (base.isNotEmpty()) {
                        out.append(decodeLatexBibText(base))
                        i = grp.next
                        continue
                    }
                }
            } else if (argPos + 1 < n && raw[argPos] == '\\') {
                val pair = raw.substring(argPos, argPos + 2)
                val mapped = punctAccent[pair]
                if (mapped != null) {
                    out.append(mapped)
                    i = argPos + 2
                    continue
                }
            } else if (argPos < n) {
                val base = raw[argPos].toString()
                val mapped = punctAccent[base]
                if (mapped != null) {
                    out.append(mapped)
                    i = argPos + 1
                    continue
                }
            }
            i += 2
            continue
        }

        if (isAsciiLetterCp(raw[i + 1].code)) {
            var cmdEnd = i + 1
            while (cmdEnd < n && isAsciiLetterCp(raw[cmdEnd].code)) cmdEnd += 1
            val cmd = raw.substring(i + 1, cmdEnd)
            val letterAccent = ACCENT_TABLES[cmd]
            if (letterAccent != null) {
                var argPos = cmdEnd
                while (argPos < n && raw[argPos].code == 32) argPos += 1
                if (argPos < n && raw[argPos].code == 123) {
                    val grp = readBalancedBraceGroup(raw, argPos)
                    if (grp != null) {
                        val mapped = letterAccent[trimBibSpace(grp.content)]
                        if (mapped != null) {
                            out.append(mapped)
                            i = grp.next
                            continue
                        }
                    }
                } else if (cmdEnd < argPos && argPos < n && isAsciiLetterCp(raw[argPos].code)) {
                    val mapped = letterAccent[raw[argPos].toString()]
                    if (mapped != null) {
                        out.append(mapped)
                        i = argPos + 1
                        continue
                    }
                }
            }
            val special = SPECIAL_MACROS[cmd]
            if (special != null) {
                var nextPos = cmdEnd
                while (nextPos < n && raw[nextPos].code == 32) nextPos += 1
                if (nextPos + 1 < n && raw[nextPos].code == 123 && raw[nextPos + 1].code == 125) {
                    nextPos += 2
                }
                out.append(special)
                i = nextPos
                continue
            }

            var endPreserve = cmdEnd
            if (endPreserve < n && raw[endPreserve].code == 123) {
                val grp = readBalancedBraceGroup(raw, endPreserve)
                if (grp != null) {
                    endPreserve = grp.next
                }
            }
            out.append(raw, i, endPreserve)
            i = endPreserve
            continue
        }

        out.append(raw[i + 1])
        i += 2
    }

    return collapseBibSpaces(norm(out.toString()).text)
}

private fun splitTopLevelBibAuthors(raw: String): List<String> {
    val parts = ArrayList<String>()
    var depth = 0
    var start = 0
    var i = 0
    val n = raw.length
    while (i < n) {
        val cu = raw[i].code
        if (cu == 92) {
            i += 2
            continue
        }
        if (cu == 123) {
            depth += 1
        } else if (cu == 125 && depth > 0) {
            depth -= 1
        } else if (depth == 0 && i > 0 && isBibWhitespaceCp(raw[i - 1].code)) {
            if (
                i + 3 < n &&
                (cu == 97 || cu == 65) &&
                (raw[i + 1].code == 110 || raw[i + 1].code == 78) &&
                (raw[i + 2].code == 100 || raw[i + 2].code == 68) &&
                isBibWhitespaceCp(raw[i + 3].code)
            ) {
                val seg = trimBibSpace(raw.substring(start, i))
                if (seg.isNotEmpty()) parts.add(seg)
                i += 4
                while (i < n && isBibWhitespaceCp(raw[i].code)) i += 1
                start = i
                continue
            }
        }
        i += 1
    }
    val tail = trimBibSpace(raw.substring(start))
    if (tail.isNotEmpty()) parts.add(tail)
    return parts
}

private fun splitTopLevelCommas(raw: String): List<String> {
    val out = ArrayList<String>()
    var depth = 0
    var start = 0
    var i = 0
    while (i < raw.length) {
        val cu = raw[i].code
        if (cu == 92) {
            i += 2
            continue
        }
        if (cu == 123) {
            depth += 1
        } else if (cu == 125 && depth > 0) {
            depth -= 1
        } else if (cu == 44 && depth == 0) {
            out.add(trimBibSpace(raw.substring(start, i)))
            start = i + 1
        }
        i += 1
    }
    out.add(trimBibSpace(raw.substring(start)))
    return out
}

private val BIB_PARTICLE_SET: Set<String> = SURNAME_PARTICLES.mapTo(HashSet()) { trimSpace(it) }

private fun parseSinglePersonalAuthor(item: String): ParsedAuthor {
    val commaParts = splitTopLevelCommas(item)
    if (commaParts.size >= 2) {
        val family = decodeLatexBibText(commaParts[0])
        val given = decodeLatexBibText(commaParts[commaParts.size - 1])
        return if (given.isNotEmpty()) ParsedAuthor(family, given) else ParsedAuthor(family)
    }
    val decoded = decodeLatexBibText(item)
    val words = decoded.split(' ').filter { it.isNotEmpty() }
    if (words.size <= 1) {
        return ParsedAuthor(decoded)
    }

    var splitIdx = words.size - 1
    var k = words.size - 2
    while (k >= 1) {
        val wLower = normLower(words[k])
        val twoWord = if (k >= 2) "${normLower(words[k - 1])} $wLower" else ""
        val firstCp = words[k][0].code
        val startsLower = firstCp in 97..122
        if (BIB_PARTICLE_SET.contains(twoWord)) {
            splitIdx = k - 1
            break
        }
        if (BIB_PARTICLE_SET.contains(wLower) || startsLower) {
            splitIdx = k
        } else {
            break
        }
        k -= 1
    }
    val given = words.subList(0, splitIdx).joinToString(" ")
    val family = words.subList(splitIdx, words.size).joinToString(" ")
    return if (given.isNotEmpty()) ParsedAuthor(family, given) else ParsedAuthor(family)
}

data class BibAuthorListResult(
    val authors: List<ParsedAuthor>,
    val firstAuthorFamily: String? = null,
    val corporateAuthor: String? = null,
)

fun parseBibAuthorList(rawAuthor: String): BibAuthorListResult {
    val items = splitTopLevelBibAuthors(trimBibSpace(rawAuthor))
    if (items.isEmpty()) return BibAuthorListResult(emptyList())

    val parsed = ArrayList<ParsedAuthor>(items.size)
    var corporateAuthor: String? = null

    for (idx in items.indices) {
        val item = trimBibSpace(items[idx])
        val unwrapped = unwrapSingleOuterBraces(item)
        if (unwrapped.wasBraced) {
            val lit = decodeLatexBibText(unwrapped.text)
            if (idx == 0) corporateAuthor = lit
            parsed.add(ParsedAuthor(family = lit, literal = lit, isCorporate = true))
        } else {
            parsed.add(parseSinglePersonalAuthor(item))
        }
    }

    val first = parsed.firstOrNull()
    return BibAuthorListResult(
        authors = parsed,
        firstAuthorFamily = if (first != null && !first.isCorporate && first.family.isNotEmpty()) first.family else null,
        corporateAuthor = if (!corporateAuthor.isNullOrEmpty()) corporateAuthor else null,
    )
}

fun assignDeterministicRefId(
    doi: String? = null,
    pmcid: String? = null,
    arxivId: String? = null,
    key: String? = null,
    raw: String? = null,
    title: String? = null,
): String {
    if (doi != null && isValidDoi(doi)) return "doi:${normLower(doi)}"
    if (pmcid != null && isValidPmcid(pmcid)) return "pmcid:$pmcid"
    if (arxivId != null && isValidArxivId(arxivId)) return "arxiv:${normLower(arxivId)}"
    val keyTrim = if (key != null) trimBibSpace(key) else ""
    if (keyTrim.isNotEmpty()) return "key:$keyTrim"
    val basis = normLower(collapseBibSpaces(raw ?: title ?: ""))
    return "local:${sha256hex(basis).substring(0, 16)}"
}

private fun extractFirstYearWithSuffix(rawYear: String): String? {
    val s = decodeLatexBibText(rawYear)
    var i = 0
    while (i + 3 < s.length) {
        val c0 = s[i].code
        val c1 = s[i + 1].code
        val c2 = s[i + 2].code
        val c3 = s[i + 3].code
        if (
            (c0 == 49 && c1 == 57 && isAsciiDigitCp(c2) && isAsciiDigitCp(c3)) ||
            (c0 == 50 && c1 == 48 && isAsciiDigitCp(c2) && isAsciiDigitCp(c3))
        ) {
            var y = s.substring(i, i + 4)
            if (i + 4 < s.length && s[i + 4].code in 97..122) {
                y += s[i + 4]
            }
            return y
        }
        i += 1
    }
    return null
}

private fun skipWsAndComments(text: String, pos: Int): Int {
    var i = pos
    while (i < text.length && isBibWhitespaceCp(text[i].code)) i += 1
    return i
}

private data class ParsedBibValue(
    val value: String,
    val rawValue: String,
    val nextPos: Int,
    val ok: Boolean,
)

private fun parseBibValueExpression(
    src: String,
    startPos: Int,
    macros: Map<String, String>,
): ParsedBibValue {
    val n = src.length
    var i = skipWsAndComments(src, startPos)
    val parts = ArrayList<String>()
    val rawStart = i
    var lastRawEnd = i

    while (i < n) {
        i = skipWsAndComments(src, i)
        if (i >= n) {
            return ParsedBibValue(parts.joinToString(""), trimBibSpace(src.substring(rawStart, lastRawEnd)), i, false)
        }
        val cu = src[i].code
        if (cu == 123) {
            var depth = 0
            val contentStart = i + 1
            var j = i
            var closed = false
            while (j < n) {
                val ch = src[j].code
                if (ch == 92 && j + 1 < n) {
                    j += 2
                    continue
                }
                if (ch == 123) {
                    depth += 1
                } else if (ch == 125) {
                    depth -= 1
                    if (depth == 0) {
                        parts.add(src.substring(contentStart, j))
                        j += 1
                        lastRawEnd = j
                        closed = true
                        break
                    }
                }
                j += 1
            }
            if (!closed) {
                return ParsedBibValue(parts.joinToString(""), trimBibSpace(src.substring(rawStart, n)), n, false)
            }
            i = j
        } else if (cu == 34) {
            var braceDepth = 0
            val contentStart = i + 1
            var j = i + 1
            var closed = false
            while (j < n) {
                val ch = src[j].code
                if (ch == 92 && j + 1 < n) {
                    j += 2
                    continue
                }
                if (ch == 123) {
                    braceDepth += 1
                } else if (ch == 125 && braceDepth > 0) {
                    braceDepth -= 1
                } else if (ch == 34 && braceDepth == 0) {
                    parts.add(src.substring(contentStart, j))
                    j += 1
                    lastRawEnd = j
                    closed = true
                    break
                }
                j += 1
            }
            if (!closed) {
                return ParsedBibValue(parts.joinToString(""), trimBibSpace(src.substring(rawStart, n)), n, false)
            }
            i = j
        } else {
            val tokStart = i
            while (i < n) {
                val ch = src[i].code
                if (isBibWhitespaceCp(ch) || ch == 35 || ch == 44 || ch == 125 || ch == 41) break
                i += 1
            }
            if (i == tokStart) {
                return ParsedBibValue(
                    parts.joinToString(""),
                    trimBibSpace(src.substring(rawStart, lastRawEnd)),
                    i,
                    parts.isNotEmpty(),
                )
            }
            val tok = src.substring(tokStart, i)
            lastRawEnd = i
            val macroHit = macros[asciiLowerIngest(tok)]
            parts.add(macroHit ?: tok)
        }

        val afterPart = skipWsAndComments(src, i)
        if (afterPart < n && src[afterPart].code == 35) {
            i = afterPart + 1
            continue
        }
        return ParsedBibValue(
            parts.joinToString(""),
            trimBibSpace(src.substring(rawStart, lastRawEnd)),
            afterPart,
            true,
        )
    }

    return ParsedBibValue(parts.joinToString(""), trimBibSpace(src.substring(rawStart, lastRawEnd)), i, false)
}

private data class BibBodyBounds(val endPos: Int, val closed: Boolean)

private fun readBibBodyBounds(src: String, openPos: Int, openChar: Int, closeChar: Int): BibBodyBounds {
    val n = src.length
    var depth = 1
    var inQuote = false
    var quoteBraceDepth = 0
    var i = openPos + 1
    while (i < n) {
        val cu = src[i].code
        if (cu == 92 && i + 1 < n) {
            i += 2
            continue
        }
        if (depth == 1) {
            if (inQuote) {
                if (cu == 123) {
                    quoteBraceDepth += 1
                } else if (cu == 125 && quoteBraceDepth > 0) {
                    quoteBraceDepth -= 1
                } else if (cu == 34 && quoteBraceDepth == 0) {
                    inQuote = false
                }
                i += 1
                continue
            }
            if (cu == 34) {
                inQuote = true
                quoteBraceDepth = 0
                i += 1
                continue
            }
        }
        if (cu == openChar || (openChar == 40 && cu == 123)) {
            depth += 1
        } else if (cu == closeChar || (openChar == 40 && cu == 125 && depth > 1)) {
            depth -= 1
            if (depth == 0 && cu == closeChar) {
                return BibBodyBounds(i, true)
            }
        }
        i += 1
    }
    return BibBodyBounds(n, false)
}

fun parseBibTex(text: String): BibParseResult {
    val n = text.length
    val macros = LinkedHashMap<String, String>()
    val rawRecords = ArrayList<IngestedBibRecord>()
    val warnings = ArrayList<String>()
    var skippedEntries = 0

    var i = 0
    while (i < n) {
        val atPos = text.indexOf('@', i)
        if (atPos == -1) break

        var nameStart = atPos + 1
        while (nameStart < n && isBibWhitespaceCp(text[nameStart].code)) nameStart += 1
        var nameEnd = nameStart
        while (nameEnd < n) {
            val cu = text[nameEnd].code
            if (!isAsciiLetterCp(cu) && !isAsciiDigitCp(cu) && cu != 95 && cu != 45) break
            nameEnd += 1
        }
        if (nameEnd == nameStart) {
            i = atPos + 1
            continue
        }

        val entryType = asciiLowerIngest(text.substring(nameStart, nameEnd))
        var openPos = nameEnd
        while (openPos < n && isBibWhitespaceCp(text[openPos].code)) openPos += 1
        if (openPos >= n) {
            skippedEntries += 1
            warnings.add("Truncated @$entryType entry at end of file")
            break
        }

        val openCh = text[openPos].code
        if (openCh != 123 && openCh != 40) {
            i = nameEnd
            continue
        }
        val closeCh = if (openCh == 123) 125 else 41
        val bodyBounds = readBibBodyBounds(text, openPos, openCh, closeCh)
        if (!bodyBounds.closed) {
            skippedEntries += 1
            warnings.add("Unclosed @$entryType entry starting at offset $atPos")
            break
        }

        val body = text.substring(openPos + 1, bodyBounds.endPos)
        i = bodyBounds.endPos + 1

        if (entryType == "comment" || entryType == "preamble") continue

        if (entryType == "string") {
            val eqIdx = body.indexOf('=')
            if (eqIdx == -1) {
                skippedEntries += 1
                warnings.add("Malformed @string definition without '='")
                continue
            }
            val macroName = asciiLowerIngest(trimBibSpace(body.substring(0, eqIdx)))
            if (macroName.isEmpty()) {
                skippedEntries += 1
                continue
            }
            val parsedVal = parseBibValueExpression(body, eqIdx + 1, macros)
            if (parsedVal.ok) {
                macros[macroName] = parsedVal.value
            } else {
                skippedEntries += 1
                warnings.add("Malformed @string value for macro \"$macroName\"")
            }
            continue
        }

        val firstComma = body.indexOf(',')
        if (firstComma == -1) {
            skippedEntries += 1
            warnings.add("Malformed @$entryType entry without field separator ','")
            continue
        }
        val key = trimBibSpace(body.substring(0, firstComma))
        if (key.isEmpty()) {
            skippedEntries += 1
            warnings.add("Malformed @$entryType entry with empty citation key")
            continue
        }

        val fields = LinkedHashMap<String, String>()
        var cur = firstComma + 1
        var entryMalformed = false

        while (cur < body.length) {
            cur = skipWsAndComments(body, cur)
            if (cur >= body.length) break
            if (body[cur].code == 44) {
                cur += 1
                continue
            }
            val fStart = cur
            while (cur < body.length) {
                val ch = body[cur].code
                if (ch == 61 || isBibWhitespaceCp(ch)) break
                cur += 1
            }
            val fieldName = asciiLowerIngest(trimBibSpace(body.substring(fStart, cur)))
            cur = skipWsAndComments(body, cur)
            if (cur >= body.length || body[cur].code != 61) {
                if (fieldName.isNotEmpty()) {
                    entryMalformed = true
                    warnings.add("Malformed field \"$fieldName\" in entry \"$key\"")
                }
                break
            }
            val parsedVal = parseBibValueExpression(body, cur + 1, macros)
            if (!parsedVal.ok) {
                entryMalformed = true
                warnings.add("Unclosed field \"$fieldName\" value in entry \"$key\"")
                break
            }
            if (fieldName.isNotEmpty() && !fields.containsKey(fieldName)) {
                fields[fieldName] = parsedVal.value
            }
            cur = parsedVal.nextPos
            if (cur < body.length && body[cur].code == 44) {
                cur += 1
            }
        }

        if (entryMalformed && fields.isEmpty()) {
            skippedEntries += 1
            continue
        }

        val rawDoi = fields["doi"] ?: fields["url"] ?: ""
        val doi = normalizeDoiVerbatim(fields["doi"] ?: "") ?: normalizeDoiVerbatim(rawDoi)
        val pmcid = normalizePmcid(fields["pmcid"] ?: fields["pmc"] ?: fields["url"] ?: "")
        val eprintType = asciiLowerIngest(fields["eprinttype"] ?: fields["archiveprefix"] ?: "")
        val eprintVal = fields["eprint"] ?: ""
        val arxivId = if (eprintType == "arxiv" || eprintType.isEmpty()) {
            normalizeArxivId(eprintVal) ?: normalizeArxivId(fields["url"] ?: "")
        } else {
            null
        }

        val rawAuthor = fields["author"] ?: fields["editor"] ?: ""
        val parsedAuthors = if (rawAuthor.isNotEmpty()) parseBibAuthorList(rawAuthor) else BibAuthorListResult(emptyList())
        val titleRaw = fields["title"] ?: fields["booktitle"] ?: ""
        val title = if (titleRaw.isNotEmpty()) decodeLatexBibText(titleRaw) else ""
        val yearRaw = fields["year"] ?: fields["date"] ?: ""
        val year = if (yearRaw.isNotEmpty()) extractFirstYearWithSuffix(yearRaw) else null
        val venueRaw = fields["journal"] ?: fields["journaltitle"] ?: fields["booktitle"] ?: fields["publisher"] ?: ""
        val venue = if (venueRaw.isNotEmpty()) decodeLatexBibText(venueRaw) else null
        val shortauthorRaw = fields["shortauthor"]
        val shortauthor = if (shortauthorRaw != null) decodeLatexBibText(shortauthorRaw) else null
        val shorthandRaw = fields["shorthand"]
        val shorthand = if (shorthandRaw != null) decodeLatexBibText(shorthandRaw) else null

        val refId = assignDeterministicRefId(doi = doi, pmcid = pmcid, arxivId = arxivId, key = key, title = title)
        rawRecords.add(
            IngestedBibRecord(
                refId = refId,
                key = key,
                aliases = listOf(key),
                sourceFormat = BibSourceFormat.BIBTEX,
                entryType = entryType,
                doi = doi,
                pmcid = pmcid,
                arxivId = arxivId,
                title = title,
                authors = parsedAuthors.authors,
                firstAuthorFamily = parsedAuthors.firstAuthorFamily,
                corporateAuthor = parsedAuthors.corporateAuthor,
                shortauthor = if (!shortauthor.isNullOrEmpty()) shortauthor else null,
                shorthand = if (!shorthand.isNullOrEmpty()) shorthand else null,
                year = year,
                venue = if (!venue.isNullOrEmpty()) venue else null,
                raw = text.substring(atPos, bodyBounds.endPos + 1),
            ),
        )
    }

    val deduped = deduplicateBibRecords(rawRecords)
    return BibParseResult(deduped.records, skippedEntries, warnings, deduped.duplicateKeys)
}

internal fun splitLinesCrlf(text: String): List<String> {
    val lines = ArrayList<String>()
    var start = 0
    val n = text.length
    var i = 0
    while (i < n) {
        val cu = text[i].code
        if (cu == 10 || cu == 13) {
            lines.add(text.substring(start, i))
            if (cu == 13 && i + 1 < n && text[i + 1].code == 10) i += 1
            start = i + 1
        }
        i += 1
    }
    lines.add(text.substring(start))
    return lines
}

private data class RisTagLine(val tag: String, val value: String)

private fun parseRisTagLine(line: String): RisTagLine? {
    if (line.length < 6) return null
    val c0 = line[0].code
    val c1 = line[1].code
    if (!isAsciiLetterCp(c0) || (!isAsciiLetterCp(c1) && !isAsciiDigitCp(c1))) return null
    if (line[2].code != 32 || line[3].code != 32 || line[4].code != 45 || line[5].code != 32) return null
    return RisTagLine(asciiUpperIngest(line.substring(0, 2)), trimBibSpace(line.substring(6)))
}

fun parseRis(text: String): BibParseResult {
    val lines = splitLinesCrlf(text)
    val rawRecords = ArrayList<IngestedBibRecord>()
    val warnings = ArrayList<String>()
    var skippedEntries = 0

    var inRecord = false
    var entryType = "article"
    var key = ""
    var title = ""
    var venue = ""
    var year: String? = null
    var doi: String? = null
    var pmcid: String? = null
    var arxivId: String? = null
    val authors = ArrayList<ParsedAuthor>()
    var lastTag = ""
    var ordinal = 0

    fun flushRecord() {
        if (!inRecord) return
        ordinal += 1
        val assignedKey = if (key.isNotEmpty()) key else "ris_$ordinal"
        if (title.isEmpty() && doi == null && authors.isEmpty()) {
            skippedEntries += 1
            warnings.add("Skipped empty RIS record \"$assignedKey\"")
        } else {
            val refId = assignDeterministicRefId(doi = doi, pmcid = pmcid, arxivId = arxivId, key = assignedKey, title = title)
            val firstAuthor = authors.firstOrNull()
            rawRecords.add(
                IngestedBibRecord(
                    refId = refId,
                    key = assignedKey,
                    aliases = listOf(assignedKey),
                    sourceFormat = BibSourceFormat.RIS,
                    entryType = entryType,
                    orderIndex = ordinal,
                    doi = doi,
                    pmcid = pmcid,
                    arxivId = arxivId,
                    title = norm(collapseBibSpaces(title)).text,
                    authors = authors.toList(),
                    firstAuthorFamily = if (firstAuthor != null && firstAuthor.family.isNotEmpty()) firstAuthor.family else null,
                    year = year,
                    venue = if (venue.isNotEmpty()) norm(collapseBibSpaces(venue)).text else null,
                ),
            )
        }
        inRecord = false
        entryType = "article"
        key = ""
        title = ""
        venue = ""
        year = null
        doi = null
        pmcid = null
        arxivId = null
        authors.clear()
        lastTag = ""
    }

    for (rawLine in lines) {
        val trimmed = trimBibSpace(rawLine)
        if (trimmed.isEmpty()) continue
        val tagged = parseRisTagLine(rawLine)
        if (tagged == null) {
            if (inRecord && lastTag == "TI") {
                title = if (title.isNotEmpty()) "$title $trimmed" else trimmed
            }
            continue
        }
        val (tag, value) = tagged
        if (tag == "TY") {
            if (inRecord) flushRecord()
            inRecord = true
            entryType = asciiLowerIngest(if (value.isNotEmpty()) value else "article")
            lastTag = tag
            continue
        }
        if (!inRecord) {
            skippedEntries += 1
            warnings.add("Ignoring RIS tag \"$tag\" outside TY..ER record")
            continue
        }
        if (tag == "ER") {
            flushRecord()
            continue
        }
        lastTag = tag
        when (tag) {
            "ID", "AN" -> {
                if (key.isEmpty() && value.isNotEmpty()) key = value
                if (tag == "AN" && pmcid == null) pmcid = normalizePmcid(value)
            }
            "AU", "A1" -> if (value.isNotEmpty()) authors.add(parseSinglePersonalAuthor(value))
            "TI", "T1", "CT" -> if (title.isEmpty()) title = value
            "PY", "Y1", "DA" -> if (year == null) year = extractFirstYearWithSuffix(value)
            "DO" -> if (doi == null) doi = normalizeDoiVerbatim(value)
            "UR" -> {
                if (doi == null) doi = normalizeDoiVerbatim(value)
                if (pmcid == null) pmcid = normalizePmcid(value)
                if (arxivId == null) arxivId = normalizeArxivId(value)
            }
            "JO", "JF", "T2", "JA" -> if (venue.isEmpty()) venue = value
        }
    }
    if (inRecord) flushRecord()

    val deduped = deduplicateBibRecords(rawRecords)
    return BibParseResult(deduped.records, skippedEntries, warnings, deduped.duplicateKeys)
}

internal fun asNonEmptyJsonString(el: JsonElement?): String? {
    val prim = el as? JsonPrimitive ?: return null
    if (!prim.isString) return null
    val s = trimBibSpace(prim.content)
    return if (s.isNotEmpty()) s else null
}

fun parseCslJson(text: String): BibParseResult {
    val parsed = try {
        Json.parseToJsonElement(text)
    } catch (_: Exception) {
        return BibParseResult(emptyList(), 1, listOf("Malformed CSL-JSON input"), emptyList())
    }

    val itemsRaw: List<JsonElement> = when (parsed) {
        is JsonArray -> parsed
        is JsonObject -> {
            val itemsEl = parsed["items"]
            if (itemsEl is JsonArray) itemsEl else listOf(parsed)
        }
        else -> {
            return BibParseResult(emptyList(), 1, listOf("CSL-JSON root must be an array or object"), emptyList())
        }
    }

    val rawRecords = ArrayList<IngestedBibRecord>()
    val warnings = ArrayList<String>()
    var skippedEntries = 0

    for (idx in itemsRaw.indices) {
        val obj = itemsRaw[idx] as? JsonObject
        if (obj == null) {
            skippedEntries += 1
            warnings.add("Skipped non-object CSL-JSON item at index $idx")
            continue
        }
        val rawId = asNonEmptyJsonString(obj["id"]) ?: asNonEmptyJsonString(obj["citation-key"])
        val rawDoi = asNonEmptyJsonString(obj["DOI"]) ?: asNonEmptyJsonString(obj["doi"]) ?: ""
        val rawUrl = asNonEmptyJsonString(obj["URL"]) ?: asNonEmptyJsonString(obj["url"]) ?: ""
        val doi = normalizeDoiVerbatim(rawDoi) ?: normalizeDoiVerbatim(rawUrl)
        val pmcid = normalizePmcid(asNonEmptyJsonString(obj["PMCID"]) ?: rawUrl)
        val arxivId = normalizeArxivId(asNonEmptyJsonString(obj["arXiv"]) ?: rawUrl)
        val title = norm(collapseBibSpaces(asNonEmptyJsonString(obj["title"]) ?: "")).text
        val venue = asNonEmptyJsonString(obj["container-title"])
        val entryType = asciiLowerIngest(asNonEmptyJsonString(obj["type"]) ?: "article")

        var year: String? = null
        val issuedObj = obj["issued"] as? JsonObject
        if (issuedObj != null) {
            val dp = issuedObj["date-parts"] as? JsonArray
            val row0 = dp?.firstOrNull() as? JsonArray
            val yEl = row0?.firstOrNull() as? JsonPrimitive
            if (yEl != null) {
                year = extractFirstYearWithSuffix(yEl.content)
            }
            if (year == null) {
                val rawIssued = asNonEmptyJsonString(issuedObj["raw"]) ?: asNonEmptyJsonString(issuedObj["literal"])
                if (rawIssued != null) year = extractFirstYearWithSuffix(rawIssued)
            }
        }

        val authors = ArrayList<ParsedAuthor>()
        var corporateAuthor: String? = null
        val rawAuthors = obj["author"] as? JsonArray
        if (rawAuthors != null) {
            for (aIdx in rawAuthors.indices) {
                val auObj = rawAuthors[aIdx] as? JsonObject ?: continue
                val literal = asNonEmptyJsonString(auObj["literal"])
                if (literal != null) {
                    val normLit = norm(literal).text
                    if (aIdx == 0) corporateAuthor = normLit
                    authors.add(ParsedAuthor(family = normLit, literal = normLit, isCorporate = true))
                    continue
                }
                val particle = asNonEmptyJsonString(auObj["non-dropping-particle"])
                val famBase = asNonEmptyJsonString(auObj["family"])
                val given = asNonEmptyJsonString(auObj["given"])
                if (famBase != null) {
                    val family = norm(if (particle != null) "$particle $famBase" else famBase).text
                    authors.add(if (given != null) ParsedAuthor(family, norm(given).text) else ParsedAuthor(family))
                }
            }
        }

        val key = rawId ?: doi ?: "csl_${idx + 1}"
        if (title.isEmpty() && doi == null && authors.isEmpty() && rawId == null) {
            skippedEntries += 1
            warnings.add("Skipped empty CSL-JSON item at index $idx")
            continue
        }

        val first = authors.firstOrNull()
        val refId = assignDeterministicRefId(doi = doi, pmcid = pmcid, arxivId = arxivId, key = key, title = title)
        rawRecords.add(
            IngestedBibRecord(
                refId = refId,
                key = key,
                aliases = listOf(key),
                sourceFormat = BibSourceFormat.CSL_JSON,
                entryType = entryType,
                orderIndex = idx + 1,
                doi = doi,
                pmcid = pmcid,
                arxivId = arxivId,
                title = title,
                authors = authors,
                firstAuthorFamily = if (first != null && !first.isCorporate && first.family.isNotEmpty()) first.family else null,
                corporateAuthor = corporateAuthor,
                year = year,
                venue = if (venue != null) norm(venue).text else null,
            ),
        )
    }

    val deduped = deduplicateBibRecords(rawRecords)
    return BibParseResult(deduped.records, skippedEntries, warnings, deduped.duplicateKeys)
}

private fun scanEmbeddedDoi(text: String): String? {
    var pos = 0
    while (pos < text.length) {
        val idx = text.indexOf("10.", pos)
        if (idx == -1) return null
        if (idx > 0 && isAsciiDigitCp(text[idx - 1].code)) {
            pos = idx + 3
            continue
        }
        var end = idx + 3
        while (end < text.length) {
            val cu = text[end].code
            if (isBibWhitespaceCp(cu) || cu == 34 || cu == 60 || cu == 62 || cu == 123 || cu == 125) break
            end += 1
        }
        var cand = text.substring(idx, end)
        while (
            cand.endsWith(".") ||
            cand.endsWith(",") ||
            cand.endsWith(";") ||
            cand.endsWith(")") ||
            cand.endsWith("]") ||
            cand.endsWith("}")
        ) {
            cand = cand.substring(0, cand.length - 1)
        }
        if (isValidDoi(cand)) return cand
        pos = idx + 3
    }
    return null
}

fun parseBibItems(source: String): BibParseResult {
    val masked = preMask(source, SourceFormat.LATEX)
    var items = masked.bibItems
    if (items.isEmpty() && source.contains("\\bibitem")) {
        val wrapped = "\\begin{thebibliography}{99}\n$source\n\\end{thebibliography}"
        items = preMask(wrapped, SourceFormat.LATEX).bibItems
    }
    val rawRecords = ArrayList<IngestedBibRecord>(items.size)
    for (i in items.indices) {
        val item = items[i]
        val cleaned = decodeLatexBibText(item.text)
        val doi = scanEmbeddedDoi(item.text) ?: scanEmbeddedDoi(cleaned)
        val year = extractFirstYearWithSuffix(cleaned)
        val refId = assignDeterministicRefId(doi = doi, key = item.key, raw = cleaned)
        rawRecords.add(
            IngestedBibRecord(
                refId = refId,
                key = item.key,
                aliases = listOf(item.key),
                sourceFormat = BibSourceFormat.BIBITEM,
                entryType = "bibitem",
                orderIndex = i + 1,
                doi = doi,
                pmcid = null,
                arxivId = null,
                title = cleaned,
                authors = emptyList(),
                year = year,
                raw = item.text,
            ),
        )
    }
    val deduped = deduplicateBibRecords(rawRecords)
    return BibParseResult(deduped.records, 0, emptyList(), deduped.duplicateKeys)
}

private fun mergeRecordFields(existing: IngestedBibRecord, incoming: IngestedBibRecord): IngestedBibRecord {
    val aliases = existing.aliases.toMutableList()
    for (a in incoming.aliases) {
        if (!aliases.contains(a)) aliases.add(a)
    }
    return existing.copy(
        aliases = aliases,
        doi = existing.doi ?: incoming.doi,
        pmcid = existing.pmcid ?: incoming.pmcid,
        arxivId = existing.arxivId ?: incoming.arxivId,
        title = if (existing.title.isNotEmpty()) existing.title else incoming.title,
        authors = if (existing.authors.isNotEmpty()) existing.authors else incoming.authors,
        firstAuthorFamily = existing.firstAuthorFamily ?: incoming.firstAuthorFamily,
        corporateAuthor = existing.corporateAuthor ?: incoming.corporateAuthor,
        shortauthor = existing.shortauthor ?: incoming.shortauthor,
        shorthand = existing.shorthand ?: incoming.shorthand,
        year = existing.year ?: incoming.year,
        venue = existing.venue ?: incoming.venue,
        orderIndex = existing.orderIndex ?: incoming.orderIndex,
        raw = existing.raw ?: incoming.raw,
    )
}

fun deduplicateBibRecords(records: List<IngestedBibRecord>): DeduplicateBibResult {
    val out = ArrayList<IngestedBibRecord>(records.size)
    val byRefId = HashMap<String, Int>()
    val byKey = HashMap<String, Int>()
    val duplicateKeys = ArrayList<String>()
    var duplicateCount = 0

    for (rec in records) {
        val hitIdx = byRefId[rec.refId] ?: byKey[rec.key]
        if (hitIdx != null) {
            out[hitIdx] = mergeRecordFields(out[hitIdx], rec)
            duplicateCount += 1
            if (!duplicateKeys.contains(rec.key)) duplicateKeys.add(rec.key)
            if (!byKey.containsKey(rec.key)) byKey[rec.key] = hitIdx
            if (!byRefId.containsKey(rec.refId)) byRefId[rec.refId] = hitIdx
        } else {
            val idx = out.size
            out.add(rec)
            byRefId[rec.refId] = idx
            byKey[rec.key] = idx
        }
    }

    return DeduplicateBibResult(out, duplicateCount, duplicateKeys)
}

fun toBibliographyEntries(records: List<IngestedBibRecord>): List<BibliographyEntry> {
    val out = ArrayList<BibliographyEntry>()
    for (rec in records) {
        val entryKeys = if (rec.aliases.isNotEmpty()) rec.aliases else listOf(rec.key)
        for (k in entryKeys) {
            out.add(
                BibliographyEntry(
                    refId = rec.refId,
                    key = k,
                    orderIndex = rec.orderIndex,
                    firstAuthorFamily = rec.firstAuthorFamily,
                    corporateAuthor = rec.corporateAuthor,
                    shortauthor = rec.shortauthor,
                    shorthand = rec.shorthand,
                    year = rec.year,
                ),
            )
        }
    }
    return out
}

fun sortBibRecordsByRefId(records: List<IngestedBibRecord>): List<IngestedBibRecord> =
    records.sortedWith { a, b -> compareCodeUnits(a.refId, b.refId) }
