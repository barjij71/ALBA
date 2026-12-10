package com.alba.assistant.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 12: the shade triage rules, pinned in three languages. */
class NotificationTriageTest {

    private fun cat(pkg: String, title: String, text: String) =
        NotificationTriage.classify(pkg, title, text)

    @Test
    fun `bank movements are money in Arabic French and English`() {
        assertEquals(
            NotificationTriage.Category.MONEY,
            cat("ma.cih.bank", "CIH Bank", "تم خصم 250,00 درهم من حسابك"),
        )
        assertEquals(
            NotificationTriage.Category.MONEY,
            cat("com.attijari", "Attijariwafa", "Virement reçu: +1 500,00 MAD"),
        )
        assertEquals(
            NotificationTriage.Category.MONEY,
            cat("com.bank", "Bank", "Payment of 89.99 MAD at Marjane"),
        )
    }

    @Test
    fun `verification codes win over money and messengers`() {
        assertEquals(
            NotificationTriage.Category.CODE,
            cat("ma.cih.bank", "CIH", "رمز التحقق الخاص بك هو 483920"),
        )
        assertEquals(
            NotificationTriage.Category.CODE,
            cat("com.whatsapp", "WhatsApp", "Your verification code is 123-456"),
        )
        assertEquals(
            NotificationTriage.Category.CODE,
            cat("com.google", "Google", "Code de vérification : 7741"),
        )
    }

    @Test
    fun `messengers are messages even when they mention money`() {
        assertEquals(
            NotificationTriage.Category.MESSAGE,
            cat("com.whatsapp", "Najoua", "صيفط ليا 200 درهم"),
        )
        assertEquals(
            NotificationTriage.Category.MESSAGE,
            cat("org.telegram.messenger", "Ahmed", "salam, labas?"),
        )
    }

    @Test
    fun `deliveries and promos sort apart`() {
        assertEquals(
            NotificationTriage.Category.DELIVERY,
            cat("ma.amana", "Amana", "طردك في الطريق، التوصيل اليوم"),
        )
        assertEquals(
            NotificationTriage.Category.PROMO,
            cat("com.jumia", "Jumia", "Soldes -50% sur tout, code promo JUMIA50"),
        )
        assertEquals(
            NotificationTriage.Category.OTHER,
            cat("com.weather", "Météo", "Demain ensoleillé à Fès"),
        )
    }

    @Test
    fun `scam flags need a real signal combination`() {
        assertTrue(
            NotificationTriage.scamFlags(
                "CIH Bank",
                "Urgent: votre compte sera bloqué, vérifiez ici bit.ly/cih-verify",
            ).contains("short_link"),
        )
        assertTrue(
            NotificationTriage.scamFlags(
                "Félicitations",
                "Vous avez gagné un iPhone! Réclamez sur https://prize.example.com",
            ).contains("prize"),
        )
        assertTrue(
            NotificationTriage.scamFlags(
                "Support",
                "أرسل المال فورًا عبر Western Union وإلا سيتم إغلاق حسابك",
            ).contains("urgency_money"),
        )
        // A normal bank notification and a normal promo stay clean.
        assertTrue(
            NotificationTriage.scamFlags(
                "CIH Bank",
                "تم خصم 250,00 درهم من حسابك. رصيدك الجديد 3 120,40 درهم",
            ).isEmpty(),
        )
        assertTrue(
            NotificationTriage.scamFlags(
                "Jumia",
                "Soldes -50% aujourd'hui seulement",
            ).isEmpty(),
        )
    }

    @Test
    fun `expenses parse Moroccan formats with direction`() {
        val debit = NotificationTriage.parseExpense(
            "CIH Bank",
            "تم خصم 1 234,56 درهم من حسابك",
        )
        assertEquals(1234.56, debit!!.amount, 0.001)
        assertEquals("MAD", debit.currency)
        assertEquals(false, debit.incoming)

        val credit = NotificationTriage.parseExpense(
            "Attijariwafa",
            "Virement reçu: +1 500,00 MAD de la part de Ahmed",
        )
        assertEquals(1500.0, credit!!.amount, 0.001)
        assertEquals(true, credit.incoming)

        val signed = NotificationTriage.parseExpense(
            "Bank",
            "-89.99 MAD payment at Marjane",
        )
        assertEquals(89.99, signed!!.amount, 0.001)
        assertEquals(false, signed.incoming)

        val currencyFirst = NotificationTriage.parseExpense(
            "CIH",
            "MAD 300 retrait au guichet",
        )
        assertEquals(300.0, currencyFirst!!.amount, 0.001)
        assertEquals(false, currencyFirst.incoming)

        assertNull(NotificationTriage.parseExpense("Météo", "Demain 24 degrés à Fès"))
        assertNull(NotificationTriage.parseExpense("WhatsApp", "salam labas"))
    }
}
