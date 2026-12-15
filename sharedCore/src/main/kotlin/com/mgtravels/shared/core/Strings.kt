package com.mgtravels.shared.core

enum class AppLanguage(val code: String, val label: String) {
    EN("en", "English"),
    HI("hi", "हिन्दी")
}

object Strings {
    fun get(lang: AppLanguage, en: String, hi: String): String =
        if (lang == AppLanguage.HI) hi else en
}

fun bi(lang: AppLanguage, en: String, hi: String): String =
    if (lang == AppLanguage.HI) hi else en
