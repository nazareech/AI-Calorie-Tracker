package com.nazareech.nutrikey.shared.core.localization

import com.nazareech.nutrikey.shared.core.AppLanguage

class LocalizedStringsProvider {

    fun get(key: DomainMessageKey, language: AppLanguage): String =
        when (language) {
            AppLanguage.UK -> ukString(key)
            AppLanguage.EN -> enString(key)
            AppLanguage.PL -> plString(key)
        }

    private fun ukString(key: DomainMessageKey): String =
        when (key) {
            DomainMessageKey.ERROR_INVALID_API_KEY ->
                "Невалідний API-ключ. Перевірте налаштування AI-провайдера."

            DomainMessageKey.ERROR_QUOTA_EXCEEDED ->
                "Вичерпано ліміт або баланс у провайдера AI. Спробуйте пізніше або поповніть баланс."

            DomainMessageKey.ERROR_VISION_NOT_SUPPORTED ->
                "Обрана модель не підтримує аналіз фото. Скористайтеся текстовим вводом або змініть модель."

            DomainMessageKey.ERROR_NETWORK_UNAVAILABLE ->
                "Немає підключення до інтернету. Ви можете скористатися офлайн-режимом."

            DomainMessageKey.ERROR_MALFORMED_RESPONSE ->
                "Не вдалося розпізнати відповідь AI. Спробуйте ще раз."

            DomainMessageKey.ERROR_STORAGE_CORRUPTED ->
                "Пошкоджений запис у захищеному сховищі очищено. Введіть ключ повторно."

            DomainMessageKey.ERROR_STORAGE_UNAVAILABLE ->
                "Захищене сховище пристрою тимчасово недоступне."

            DomainMessageKey.ERROR_INVALID_INPUT ->
                "Введено некоректні дані. Перевірте значення та спробуйте ще раз."

            DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE ->
                "Час оновити ваші дані"

            DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_BODY ->
                "Зафіксуйте поточну вагу, щоб оновити графік прогресу та скоригувати норму калорій."

            DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE ->
                "Підсумки тижня чекають на вас"

            DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_BODY ->
                "Минулий тиждень завершено! Натисніть, щоб згенерувати статистику та персональні поради від AI."

            DomainMessageKey.WIDGET_CALORIES_REMAINING -> "Залишилось"
            DomainMessageKey.WIDGET_CALORIES_OVER -> "Понад норму"
            DomainMessageKey.WIDGET_PROTEIN -> "Білки"
            DomainMessageKey.WIDGET_CARBS -> "Вуглеводи"
            DomainMessageKey.WIDGET_FAT -> "Жири"
            DomainMessageKey.WIDGET_WATER -> "Вода"
            DomainMessageKey.WIDGET_ADD_WATER_250 -> "+250 мл"
            DomainMessageKey.WIDGET_ADD_MEAL -> "+ Їжа"
        }

    private fun enString(key: DomainMessageKey): String =
        when (key) {
            DomainMessageKey.ERROR_INVALID_API_KEY ->
                "Invalid API key. Please check your AI provider settings."

            DomainMessageKey.ERROR_QUOTA_EXCEEDED ->
                "AI provider quota or rate limit exceeded. Try again later or top up your balance."

            DomainMessageKey.ERROR_VISION_NOT_SUPPORTED ->
                "The selected model does not support photo analysis. Use text input or switch models."

            DomainMessageKey.ERROR_NETWORK_UNAVAILABLE ->
                "No internet connection. You can continue using offline features."

            DomainMessageKey.ERROR_MALFORMED_RESPONSE ->
                "Could not parse the AI response. Please try again."

            DomainMessageKey.ERROR_STORAGE_CORRUPTED ->
                "Corrupted secure storage entry was cleared. Please enter your key again."

            DomainMessageKey.ERROR_STORAGE_UNAVAILABLE ->
                "Device secure storage is currently unavailable."

            DomainMessageKey.ERROR_INVALID_INPUT ->
                "Invalid input provided. Please check your values and try again."

            DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE ->
                "Time to update your progress"

            DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_BODY ->
                "Log your current weight to update your progress chart and recalculate your calorie target."

            DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE ->
                "Your weekly summary is ready"

            DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_BODY ->
                "Last week is complete! Tap to generate your weekly statistics and personalized AI tips."

            DomainMessageKey.WIDGET_CALORIES_REMAINING -> "Remaining"
            DomainMessageKey.WIDGET_CALORIES_OVER -> "Over target"
            DomainMessageKey.WIDGET_PROTEIN -> "Protein"
            DomainMessageKey.WIDGET_CARBS -> "Carbs"
            DomainMessageKey.WIDGET_FAT -> "Fat"
            DomainMessageKey.WIDGET_WATER -> "Water"
            DomainMessageKey.WIDGET_ADD_WATER_250 -> "+250 ml"
            DomainMessageKey.WIDGET_ADD_MEAL -> "+ Meal"
        }

    private fun plString(key: DomainMessageKey): String =
        when (key) {
            DomainMessageKey.ERROR_INVALID_API_KEY ->
                "Nieprawidłowy klucz API. Sprawdź ustawienia dostawcy AI."

            DomainMessageKey.ERROR_QUOTA_EXCEEDED ->
                "Przekroczono limit lub saldo u dostawcy AI. Spróbuj później lub doładuj konto."

            DomainMessageKey.ERROR_VISION_NOT_SUPPORTED ->
                "Wybrany model nie obsługuje analizy zdjęć. Użyj opisu tekstowego lub zmień model."

            DomainMessageKey.ERROR_NETWORK_UNAVAILABLE ->
                "Brak połączenia z internetem. Możesz korzystać z trybu offline."

            DomainMessageKey.ERROR_MALFORMED_RESPONSE ->
                "Nie udało się przetworzyć odpowiedzi AI. Spróbuj ponownie."

            DomainMessageKey.ERROR_STORAGE_CORRUPTED ->
                "Uszkodzony wpis w bezpiecznym magazynie został wyczyszczony. Wprowadź klucz ponownie."

            DomainMessageKey.ERROR_STORAGE_UNAVAILABLE ->
                "Bezpieczny magazyn urządzenia jest chwilowo niedostępny."

            DomainMessageKey.ERROR_INVALID_INPUT ->
                "Wprowadzono nieprawidłowe dane. Sprawdź wartości i spróbuj ponownie."

            DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE ->
                "Czas zaktualizować swoje dane"

            DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_BODY ->
                "Zapisz bieżącą wagę, aby zaktualizować wykres postępów i przeliczyć limit kalorii."

            DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE ->
                "Podsumowanie tygodnia czeka"

            DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_BODY ->
                "Miniony tydzień dobiegł końca! Dotknij, aby wygenerować statystyki i porady od AI."

            DomainMessageKey.WIDGET_CALORIES_REMAINING -> "Pozostało"
            DomainMessageKey.WIDGET_CALORIES_OVER -> "Ponad normę"
            DomainMessageKey.WIDGET_PROTEIN -> "Białko"
            DomainMessageKey.WIDGET_CARBS -> "Węglowodany"
            DomainMessageKey.WIDGET_FAT -> "Tłuszcze"
            DomainMessageKey.WIDGET_WATER -> "Woda"
            DomainMessageKey.WIDGET_ADD_WATER_250 -> "+250 ml"
            DomainMessageKey.WIDGET_ADD_MEAL -> "+ Posiłek"
        }
}
