package com.example.core

import androidx.compose.runtime.compositionLocalOf

enum class AppLanguage(val code: String, val label: String) {
    EN("en", "English"),
    HI("hi", "हिन्दी")
}

val LocalAppLanguage = compositionLocalOf { AppLanguage.EN }

object Strings {
    fun get(lang: AppLanguage, en: String, hi: String): String =
        if (lang == AppLanguage.HI) hi else en
}

fun bi(lang: AppLanguage, en: String, hi: String): String =
    if (lang == AppLanguage.HI) hi else en
