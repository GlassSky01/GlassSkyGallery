package com.glasssky.privateapp.classifygallery.data.model

import java.text.Collator
import java.util.Locale

private fun chineseCollator(): Collator = Collator.getInstance(Locale.CHINA)

fun <T> compareByChinese(selector: (T) -> String): Comparator<T> {
    val collator = chineseCollator()
    return Comparator { left, right ->
        collator.compare(selector(left), selector(right))
    }
}
