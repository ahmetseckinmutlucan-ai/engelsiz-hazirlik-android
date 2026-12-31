package com.engelsizhazirlik.app.parser

import java.util.Locale

/**
 * Universal catalog of Turkish exam subjects, sections, units, topics, test types, and practice exams.
 * Covers EKPSS, YKS (TYT/AYT/YDT), LGS, KPSS (Genel/Eğitim/Alan/ÖABT), ALES, DGS, YDS/YÖKDİL,
 * question banks, and hybrid study+test books.
 */
object TurkishExamCatalog {

    private val trLocale: Locale = Locale.forLanguageTag("tr-TR")

    private data class SubjectRule(
        val canonicalTitle: String,
        val regex: Regex
    )

    private val leadingSectionNoiseRegex = Regex(
        """^\s*(?:(?:[IVX]+|\d+)\s*\.?\s*(?:OTURUM|BÖLÜM|BOLUM|TEST|OTURUMU|KISIM)\s*[:\-–.]?\s*|SÖZEL\s+BÖLÜM\s*[-–:]\s*|SAYISAL\s+BÖLÜM\s*[-–:]\s*)+"""
    )

    private val trailingSubjectNoiseRegex = Regex(
        """\s*(?:\(\s*\d+\s*SORU\s*\)|[-–:]?\s*\d+\s*SORU(?:LUK)?|(?<![\p{L}\d])(?:TESTİ|TESTI|BÖLÜMÜ|BOLUMU|SORULARI|ALANI|DERSİ|DERSI|OTURUMU|TEST|BÖLÜM)(?![\p{L}\d]))+\s*$"""
    )

    private val subjectRules: List<SubjectRule> = listOf(
        // Multi-word / specific exam sections FIRST so they beat shorter generic names
        SubjectRule(
            "Türk Dili ve Edebiyatı - Sosyal Bilimler-1",
            Regex("""^TÜRK\s+DİLİ\s+VE\s+EDEBİYATI\s*[-–/]?\s*SOSYAL(?:\s+BİLİMLER)?\s*[-–]?\s*1$""")
        ),
        SubjectRule(
            "Edebiyat - Sosyal Bilimler-1",
            Regex("""^EDEBİYAT\s*[-–/]?\s*SOSYAL(?:\s+BİLİMLER)?\s*[-–]?\s*1$""")
        ),
        SubjectRule(
            "Türk Dili ve Edebiyatı",
            Regex("""^TÜRK\s+DİLİ\s+VE\s+EDEBİYATI$""")
        ),
        SubjectRule(
            "Sosyal Bilimler-2",
            Regex("""^SOSYAL(?:\s+BİLİMLER)?\s*[-–]?\s*2$""")
        ),
        SubjectRule(
            "Sosyal Bilimler-1",
            Regex("""^SOSYAL(?:\s+BİLİMLER)?\s*[-–]?\s*1$""")
        ),
        SubjectRule(
            "T.C. İnkılap Tarihi ve Atatürkçülük",
            Regex("""^(?:T\.?\s*C\.?\s*)?İNKILAP\s+TARİHİ(?:\s+VE\s+ATATÜRKÇÜLÜK)?$""")
        ),
        SubjectRule(
            "Din Kültürü ve Ahlak Bilgisi",
            Regex("""^DİN\s+KÜLTÜRÜ(?:\s+VE\s+AHLAK\s+BİLGİSİ)?$""")
        ),
        SubjectRule(
            "Genel Yetenek",
            Regex("""^GENEL\s+YETENEK$""")
        ),
        SubjectRule(
            "Genel Kültür",
            Regex("""^GENEL\s+KÜLTÜR$""")
        ),
        SubjectRule(
            "Eğitim Bilimleri",
            Regex("""^EĞİTİM\s+BİLİMLERİ$""")
        ),
        SubjectRule(
            "Alan Bilgisi",
            Regex("""^ALAN\s+BİLGİSİ$""")
        ),
        SubjectRule(
            "ÖABT",
            Regex("""^ÖABT$""")
        ),
        SubjectRule(
            "Temel Matematik",
            Regex("""^TEMEL\s+MATEMATİK$""")
        ),
        SubjectRule(
            "Fen Bilimleri",
            Regex("""^FEN\s+(?:BİLİMLERİ|BİLİMİ|VE\s+TEKNOLOJİ)$""")
        ),
        SubjectRule(
            "Sosyal Bilimler",
            Regex("""^SOSYAL\s+BİLİMLER$""")
        ),
        SubjectRule(
            "Güncel Bilgiler",
            Regex("""^GÜNCEL\s+BİLGİLER$""")
        ),
        SubjectRule(
            "Kamu Yönetimi",
            Regex("""^KAMU\s+YÖNETİMİ$""")
        ),
        SubjectRule(
            "Uluslararası İlişkiler",
            Regex("""^ULUSLARARASI\s+İLİŞKİLER$""")
        ),
        SubjectRule(
            "Çalışma Ekonomisi",
            Regex("""^ÇALIŞMA\s+EKONOMİSİ(?:\s+VE\s+ENDÜSTRİ\s+İLİŞKİLERİ)?$""")
        ),
        SubjectRule(
            "Sayısal Bölüm",
            Regex("""^SAYISAL(?:\s+YETENEK|\s+BÖLÜM)?(?:\s*[-–]?\s*[12])?$""")
        ),
        SubjectRule(
            "Sözel Bölüm",
            Regex("""^SÖZEL(?:\s+YETENEK|\s+BÖLÜM)?(?:\s*[-–]?\s*[12])?$""")
        ),
        SubjectRule(
            "Yabancı Dil",
            Regex("""^YABANCI\s+DİL$""")
        ),
        SubjectRule(
            "YDS İngilizce",
            Regex("""^YDS\s+İNGİLİZCE$""")
        ),
        SubjectRule(
            "YÖKDİL Fen Bilimleri",
            Regex("""^YÖKDİL\s+FEN(?:\s+BİLİMLERİ)?$""")
        ),
        SubjectRule(
            "YÖKDİL Sağlık Bilimleri",
            Regex("""^YÖKDİL\s+SAĞLIK(?:\s+BİLİMLERİ)?$""")
        ),
        SubjectRule(
            "YÖKDİL Sosyal Bilimler",
            Regex("""^YÖKDİL\s+SOSYAL(?:\s+BİLİMLERİ)?$""")
        ),
        SubjectRule(
            "Kelime ve Dilbilgisi",
            Regex("""^(?:KELİME\s+VE\s+DİLBİLGİSİ|VOCABULARY(?:\s+AND\s+GRAMMAR)?|GRAMMAR)$""")
        ),
        SubjectRule(
            "Cloze Test",
            Regex("""^CLOZE(?:\s+TEST)?$""")
        ),
        SubjectRule(
            "Cümle Tamamlama",
            Regex("""^CÜMLE\s+TAMAMLAMA$""")
        ),
        SubjectRule(
            "İngilizce-Türkçe Çeviri",
            Regex("""^İNGİLİZCE\s*[-–/]\s*TÜRKÇE\s+ÇEVİRİ$""")
        ),
        SubjectRule(
            "Türkçe-İngilizce Çeviri",
            Regex("""^TÜRKÇE\s*[-–/]\s*İNGİLİZCE\s+ÇEVİRİ$""")
        ),
        SubjectRule(
            "Diyalog Tamamlama",
            Regex("""^DİYALOG\s+TAMAMLAMA$""")
        ),
        SubjectRule(
            "Yakın Anlamlı Cümle",
            Regex("""^YAKIN\s+ANLAMLI\s+CÜMLE(?:LER)?$""")
        ),
        SubjectRule(
            "Paragraf Tamamlama",
            Regex("""^PARAGRAF\s+TAMAMLAMA$""")
        ),
        SubjectRule(
            "Anlam Bütünlüğünü Bozan Cümle",
            Regex("""^ANLAM\s+BÜTÜNLÜĞÜNÜ\s+BOZAN\s+CÜMLE(?:LER)?$""")
        ),
        SubjectRule(
            "Felsefe Grubu",
            Regex("""^FELSEFE\s+GRUBU$""")
        ),
        SubjectRule("Türkçe", Regex("""^TÜRKÇE$""")),
        SubjectRule("Matematik", Regex("""^MATEMATİK$""")),
        SubjectRule("Geometri", Regex("""^GEOMETRİ$""")),
        SubjectRule("Tarih-1", Regex("""^TARİH\s*[-–]\s*1$""")),
        SubjectRule("Tarih-2", Regex("""^TARİH\s*[-–]\s*2$""")),
        SubjectRule("Tarih", Regex("""^TARİH$""")),
        SubjectRule("Coğrafya-1", Regex("""^COĞRAFYA\s*[-–]\s*1$""")),
        SubjectRule("Coğrafya-2", Regex("""^COĞRAFYA\s*[-–]\s*2$""")),
        SubjectRule("Coğrafya", Regex("""^COĞRAFYA$""")),
        SubjectRule("Vatandaşlık", Regex("""^VATANDAŞLIK$""")),
        SubjectRule("Anayasa", Regex("""^ANAYASA$""")),
        SubjectRule("Fizik", Regex("""^FİZİK$""")),
        SubjectRule("Kimya", Regex("""^KİMYA$""")),
        SubjectRule("Biyoloji", Regex("""^BİYOLOJİ$""")),
        SubjectRule("Felsefe", Regex("""^FELSEFE$""")),
        SubjectRule("Psikoloji", Regex("""^PSİKOLOJİ$""")),
        SubjectRule("Sosyoloji", Regex("""^SOSYOLOJİ$""")),
        SubjectRule("Mantık", Regex("""^MANTIK$""")),
        SubjectRule("İngilizce", Regex("""^İNGİLİZCE$""")),
        SubjectRule("Almanca", Regex("""^ALMANCA$""")),
        SubjectRule("Fransızca", Regex("""^FRANSIZCA$""")),
        SubjectRule("Hukuk", Regex("""^HUKUK$""")),
        SubjectRule("İktisat", Regex("""^İKTİSAT$""")),
        SubjectRule("İşletme", Regex("""^İŞLETME$""")),
        SubjectRule("Maliye", Regex("""^MALİYE$""")),
        SubjectRule("Muhasebe", Regex("""^MUHASEBE$""")),
        SubjectRule("Paragraf", Regex("""^PARAGRAF$"""))
    )

    private val examHeadingRegex = Regex(
        """(?i)^\s*(?:(?:EKPSS|YKS|TYT|AYT|YDT|LGS|KPSS|ALES|DGS|YDS|YÖKDİL|GENEL)\s+)*(?:(\d+)\s*\.\s*)?(?:DENEME(?:\s+SINAVI)?|GENEL\s+DENEME)\s*[:\-–]?\s*(.*)$"""
    )

    private val testHeadingRegex = Regex(
        """(?i)^\s*(?:(\d+)\s*\.\s*)?(?:KAZANIM\s+KAVRAMA\s+TESTİ|KAZANIM\s+TESTİ|KONU\s+TARAMA\s+TESTİ|TARAMA\s+TESTİ|KAVRAMA\s+TESTİ|PEKİŞTİRME\s+TESTİ|UYGULAMA\s+TESTİ|ÜNİTE\s+DEĞERLENDİRME\s+TESTİ|GENEL\s+TEKRAR\s+TESTİ|BÖLÜM\s+SONU\s+TESTİ|KARMA\s+TEST|ÖSYM\s+TADINDA\s+TEST|YENİ\s+NESİL\s+TEST|TEST)\s*[:\-–]?\s*(.*)$"""
    )

    private val topicHeadingRegex = Regex(
        """(?i)^\s*(?:(?:\d+)\s*\.\s*)?(?:KONU\s+ANLATIMI|KONU\s+ÖZETİ|KONU)\s*[:\-–]?\s*(.+)$"""
    )

    private val unitHeadingRegex = Regex(
        """(?i)^\s*(?:(?:\d+)\s*\.\s*(?:ÜNİTE|BÖLÜM|MODÜL)\b.*|(?:ÜNİTE|BÖLÜM|MODÜL)\s*\d+\b.*)$"""
    )

    private val sectionQualifierRegex = Regex("""(?i)\b(SAYISAL|SÖZEL)\s*[-–]?\s*([12])\b""")

    fun matchSubjectHeading(rawLine: String): String? {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.length > 90) return null
        // Never treat a numbered question stem or option line as a subject heading
        if (Regex("""^\d+\s*[\.\)]\s+[a-zçğıöşü]""").containsMatchIn(trimmed)) return null
        if (Regex("""^[A-E]\s*[\)\.\-]\s""").containsMatchIn(trimmed)) return null
        // Exclude answer key headers or question-count prose sentences
        if (trimmed.endsWith("?") || trimmed.endsWith(",")) return null
        if (trimmed.contains("CEVAP ANAHTARI", ignoreCase = true)) return null

        val cleaned = normalizeSubjectCandidate(trimmed)
        if (cleaned.isEmpty()) return null

        for (rule in subjectRules) {
            if (rule.regex.matches(cleaned)) {
                val qual = sectionQualifierRegex.find(cleaned)
                if (qual != null && (rule.canonicalTitle == "Sayısal Bölüm" || rule.canonicalTitle == "Sözel Bölüm")) {
                    val base = if (qual.groupValues[1].uppercase(trLocale) == "SAYISAL") "Sayısal" else "Sözel"
                    return "$base-${qual.groupValues[2]}"
                }
                return rule.canonicalTitle
            }
        }
        return null
    }

    fun matchExamHeading(rawLine: String): String? {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.length > 90) return null
        if (trimmed.endsWith("?")) return null
        val match = examHeadingRegex.matchEntire(trimmed) ?: return null
        val trailing = match.groupValues[2].trim()
        if (trailing.length > 45) return null
        return trimmed.replace(Regex("""\s+"""), " ")
    }

    fun matchTestHeading(rawLine: String): String? {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.length > 80) return null
        if (trimmed.endsWith("?")) return null
        val match = testHeadingRegex.matchEntire(trimmed) ?: return null
        val trailing = match.groupValues[2].trim()
        if (trailing.length > 40) return null
        // Avoid matching prose sentences like "Test çözümlerini dikkatlice okuyunuz."
        if (trailing.contains(' ') && trailing.split(Regex("""\s+""")).size > 4 &&
            !trailing.any { it.isDigit() }
        ) {
            return null
        }
        return trimmed.replace(Regex("""\s+"""), " ")
    }

    fun matchTopicHeading(rawLine: String): String? {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.length > 95) return null
        if (trimmed.endsWith("?")) return null
        val match = topicHeadingRegex.matchEntire(trimmed) ?: return null
        val title = match.groupValues[1].trim()
        if (title.length > 75 || title.endsWith(".")) return null
        return title.ifEmpty { trimmed }
    }

    fun matchUnitHeading(rawLine: String): String? {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.length > 95) return null
        if (trimmed.endsWith("?")) return null
        if (matchSubjectHeading(trimmed) != null) return null
        if (matchTestHeading(trimmed) != null) return null
        if (matchExamHeading(trimmed) != null) return null
        return if (unitHeadingRegex.matches(trimmed)) {
            trimmed.replace(Regex("""\s+"""), " ")
        } else {
            null
        }
    }

    fun canonicalizeSectionOrSubject(rawName: String): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return "Genel"
        return matchSubjectHeading(trimmed) ?: trimmed
    }

    private fun normalizeSubjectCandidate(raw: String): String {
        var text = raw
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd(':', '-', '–', '.', ' ')
            .uppercase(trLocale)
        // Preserve leading "T.C." while stripping decorative prefixes like "1. BÖLÜM:"
        if (!text.startsWith("T.C")) {
            text = text.replace(leadingSectionNoiseRegex, "").trim()
        }
        text = text.replace(trailingSubjectNoiseRegex, "").trim()
        text = text.trimStart(':', '-', '–', ' ').trimEnd(':', '-', '–', '.', ' ')
        return text
    }
}
