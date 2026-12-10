package com.alba.assistant.notify

/**
 * Deterministic triage of what lands in Hassan's shade
 * (Phase 12): every captured notification is sorted into one
 * honest bucket by rules he can inspect — no model, no
 * guessing. The same rules power the scam shield's flags and
 * the expense ledger's amounts. Pure Kotlin, unit-tested.
 */
object NotificationTriage {

    enum class Category { MONEY, CODE, DELIVERY, MESSAGE, PROMO, OTHER }

    /** A parsed money movement: [amount] in [currency], in or out. */
    data class Expense(
        val amount: Double,
        val currency: String,
        val incoming: Boolean,
    )

    private val messengerPackages = listOf(
        "whatsapp", "telegram", "messenger", "instagram",
        "signal", "viber", "imo", "snapchat",
    )

    private val codeWords = listOf(
        "رمز التحقق", "رمزك", "كود التحقق", "verification code",
        "code de vérification", "code de verification", "otp",
        "one-time", "رمز التأكيد", "code de confirmation",
        "confirmation code", "رمز الدخول",
    )

    private val moneyWords = listOf(
        "بنك", "banque", "bank", "cih", "attijari", "bmce",
        "bank of africa", "barid", "compte", "حسابك",
        // Not bare "solde": "soldes" (sales) contains it.
        "votre solde", "solde:", "solde :",
        "رصيد", "خصم", "débit", "debit", "virement", "تحويل",
        "paiement", "دفع", "reçu", "توصلت", "استلمت", "retrait",
        "سحب", "dépôt", "إيداع", "crédit", "شراء", "achat",
        "carte", "بطاقتك", "cash plus", "wafacash", "orange money",
        "inwi money", "m-wallet", "payzone",
    )

    private val deliveryWords = listOf(
        "livraison", "توصيل", "colis", "طرد", "commande", "طلبك",
        "shipped", "out for delivery", "amana", "aramex", "dhl",
        "تم الشحن", "في الطريق", "en cours de livraison",
    )

    private val promoWords = listOf(
        "promo", "تخفيض", "soldes", "عرض خاص", "offre", "gratuit",
        "مجاني", "discount", "réduction", "خصومات", "code promo",
        "كود خصم", "-50%", "-30%", "-20%",
    )

    fun classify(packageName: String, title: String, text: String): Category {
        val body = "$title $text".lowercase()
        val pkg = packageName.lowercase()
        if (codeWords.any { body.contains(it) } || looksLikeCode(body)) {
            return Category.CODE
        }
        if (messengerPackages.any { pkg.contains(it) }) return Category.MESSAGE
        if (moneyWords.any { body.contains(it) } || parseExpense(title, text) != null) {
            return Category.MONEY
        }
        if (deliveryWords.any { body.contains(it) }) return Category.DELIVERY
        if (promoWords.any { body.contains(it) }) return Category.PROMO
        return Category.OTHER
    }

    /** A bare 4–8 digit code near the word code/رمز. */
    private fun looksLikeCode(body: String): Boolean {
        if (!body.contains("code") && !body.contains("رمز") && !body.contains("كود")) {
            return false
        }
        return Regex("""(?<!\d)\d{4,8}(?!\d)""").containsMatchIn(body)
    }

    // ---- Scam shield -------------------------------------------------

    private val shortLinks = listOf(
        "bit.ly", "tinyurl", "cutt.ly", "rb.gy", "shorturl",
        "t.co/", "is.gd", "ow.ly", "rebrand.ly", "bl.ink",
    )

    private val urgencyWords = listOf(
        "urgent", "عاجل", "فورًا", "فورا", "immédiatement",
        "immediatement", "سيتم إغلاق", "sera bloqué", "sera bloque",
        "will be blocked", "account suspended", "تم تعليق حسابك",
        "expire aujourd", "ينتهي اليوم", "dernier rappel",
        "آخر تنبيه", "action required", "تحقق الآن",
    )

    private val prizeWords = listOf(
        "you won", "you have won", "ربحت", "félicitations",
        "felicitations", "gagné", "gagne", "prize", "جائزة",
        "winner", "الفائز", "مبروك ربحت",
    )

    private val credentialWords = listOf(
        "password", "mot de passe", "كلمة السر", "كلمة المرور",
        "pin code", "code pin", "الرقم السري", "cvv",
    )

    private val moneyAskWords = listOf(
        "send money", "أرسل المال", "ارسل المال", "envoyez",
        "western union", "gift card", "بطاقة هدية", "transférez",
        "حوّل مبلغ", "حول مبلغ",
    )

    /**
     * Why a notification smells like a scam, as stable reason
     * keys the UI localizes. Empty = nothing suspicious found.
     * A single weak signal alone never flags: a short link, a
     * credential ask, or a prize claim flags on its own;
     * urgency flags only when money is being asked for.
     */
    fun scamFlags(title: String, text: String): List<String> {
        val body = "$title $text".lowercase()
        val flags = mutableListOf<String>()
        val hasShortLink = shortLinks.any { body.contains(it) }
        val hasCredentialAsk = credentialWords.any { body.contains(it) }
        val hasPrize = prizeWords.any { body.contains(it) }
        val hasUrgency = urgencyWords.any { body.contains(it) }
        val hasMoneyAsk = moneyAskWords.any { body.contains(it) }
        if (hasShortLink && (hasUrgency || hasPrize || hasCredentialAsk || hasMoneyAsk)) {
            flags += "short_link"
        }
        if (hasCredentialAsk && (body.contains("http") || hasUrgency)) {
            flags += "credential_ask"
        }
        if (hasPrize && (body.contains("http") || hasMoneyAsk)) {
            flags += "prize"
        }
        if (hasUrgency && hasMoneyAsk) flags += "urgency_money"
        return flags
    }

    // ---- Expense parsing ----------------------------------------------

    private val incomingWords = listOf(
        "reçu", "recu", "توصلت", "استلمت", "crédit", "credit",
        "إيداع", "dépôt", "depot", "received", "تم استلام",
        "virement reçu", "تحويل وارد",
    )

    private val outgoingWords = listOf(
        "خصم", "débit", "debit", "paiement", "دفع", "retrait",
        "سحب", "شراء", "achat", "تم خصم", "purchase", "payment",
    )

    /**
     * The amount in a bank-style notification, or null. Handles
     * Moroccan formats: «1 234,56 MAD», «250.00 DH», «خصم 300
     * درهم», «+1 500,00 MAD». Direction comes from the words;
     * an explicit sign wins over words.
     */
    fun parseExpense(title: String, text: String): Expense? {
        val body = "$title $text"
        val lower = body.lowercase()
        val match = AMOUNT_REGEX.find(body) ?: return null
        val rawAmount = match.groupValues[1].ifEmpty { match.groupValues[4] }
        val currency = match.groupValues[2].ifEmpty { match.groupValues[3] }
            .uppercase().replace("درهم", "MAD").replace("DH", "MAD")
            .replace("DIRHAM", "MAD").replace("€", "EUR").replace("$", "USD")
        val amount = parseAmount(rawAmount)?.let { kotlin.math.abs(it) } ?: return null
        if (amount <= 0.0) return null
        val signed = rawAmount.trimStart()
        val incoming = when {
            signed.startsWith("+") -> true
            signed.startsWith("-") -> false
            incomingWords.any { lower.contains(it) } -> true
            outgoingWords.any { lower.contains(it) } -> false
            else -> false
        }
        return Expense(amount, currency, incoming)
    }

    /** "1 234,56" / "1,234.56" / "250.00" / "300" → Double. */
    private fun parseAmount(raw: String): Double? {
        val cleaned = raw.replace(" ", "").replace(" ", "")
        val normalized = when {
            cleaned.contains(",") && cleaned.contains(".") -> {
                // The last separator is the decimal one.
                if (cleaned.lastIndexOf(",") > cleaned.lastIndexOf(".")) {
                    cleaned.replace(".", "").replace(",", ".")
                } else {
                    cleaned.replace(",", "")
                }
            }
            cleaned.contains(",") -> {
                val parts = cleaned.split(",")
                if (parts.last().length == 2) cleaned.replace(",", ".")
                else cleaned.replace(",", "")
            }
            else -> cleaned
        }
        return normalized.toDoubleOrNull()
    }

    // Amount before currency, or currency before amount.
    private val AMOUNT_REGEX = Regex(
        """([+-]?\s*\d[\d\s.,]*\d|\d)\s*(MAD|DH|درهم|dirhams?|EUR|€|USD|\$)""" +
            """|(MAD|DH|درهم|dirhams?|EUR|€|USD|\$)\s*([+-]?\s*\d[\d\s.,]*\d|\d)""",
        RegexOption.IGNORE_CASE,
    )
}
