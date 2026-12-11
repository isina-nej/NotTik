package com.nottik.app.utils

import kotlin.math.exp
import kotlin.math.ln

/** Small on-device multinomial Naive Bayes model trained only on bundled synthetic examples.
 * Labels are suggestions, not a security or importance decision. No user training or telemetry.
 */
object LocalClassifier {
    private val examples = linkedMapOf(
        "message" to listOf("new message chat reply sender conversation", "پیام جدید گفتگو پاسخ مخاطب چت", "unread direct message پیام خوانده نشده"),
        "finance" to listOf("payment transaction bank balance invoice purchase", "پرداخت تراکنش بانک موجودی فاکتور خرید", "deposit withdrawal transfer واریز برداشت انتقال"),
        "delivery" to listOf("delivery package shipment courier tracking order shipped", "ارسال بسته پیک رهگیری سفارش تحویل", "parcel arriving shipment مرسوله پستی"),
        "calendar" to listOf("calendar meeting appointment reminder event schedule", "تقویم جلسه قرار یادآوری رویداد زمانبندی", "meeting starts appointment tomorrow جلسه فردا"),
        "system" to listOf("battery charging update download storage system connection", "باتری شارژ بروزرسانی دانلود حافظه سیستم اتصال", "software installation wifi network نصب نرم افزار")
    )
    private val word = Regex("[\\p{L}\\p{N}]+")
    private fun terms(text: String): List<String> = word.findAll(text.lowercase().take(5000))
        .map { it.value }.filter { it.length >= 2 }.take(100).toList()
    private val counts = examples.mapValues { (_, rows) -> rows.flatMap(::terms).groupingBy { it }.eachCount() }
    private val vocabulary = counts.values.flatMap { it.keys }.toSet()
    private val totals = counts.mapValues { (_, count) -> count.values.sum() }

    data class Prediction(val category: String, val confidence: Double)
    fun classify(text: String): Prediction {
        val known = terms(text).filter { it in vocabulary }
        if (known.isEmpty()) return Prediction("other", 0.0)
        val scores = counts.mapValues { (label, model) ->
            known.sumOf { term -> ln(((model[term] ?: 0) + 1.0) / (totals.getValue(label) + vocabulary.size)) }
        }
        val best = scores.maxByOrNull { it.value } ?: return Prediction("other", 0.0)
        val probability = 1.0 / scores.values.sumOf { exp(it - best.value) }
        return if (probability < 0.45) Prediction("other", probability) else Prediction(best.key, probability)
    }
}
