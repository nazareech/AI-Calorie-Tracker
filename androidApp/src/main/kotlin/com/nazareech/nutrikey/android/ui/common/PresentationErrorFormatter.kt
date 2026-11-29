package com.nazareech.nutrikey.android.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.shared.presentation.common.PresentationAiError
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportError

@Composable
fun PresentationAiError.toLocalizedMessage(): String = when (this) {
    is PresentationAiError.MissingApiKey -> stringResource(R.string.error_missing_api_key)
    is PresentationAiError.InvalidApiKey -> stringResource(R.string.error_invalid_api_key, provider.name)
    is PresentationAiError.QuotaOrBalanceExceeded -> stringResource(R.string.error_quota_exceeded, provider.name)
    is PresentationAiError.VisionNotSupported -> stringResource(
        R.string.add_meal_vision_unsupported_body,
        provider.name,
        modelId,
    )

    is PresentationAiError.NetworkUnavailable -> stringResource(R.string.error_network_unavailable)
    is PresentationAiError.Timeout -> stringResource(R.string.error_timeout)
    is PresentationAiError.ProviderServerError -> stringResource(R.string.error_server, provider.name, httpStatus)
    is PresentationAiError.InvalidAiResponse -> stringResource(R.string.error_invalid_response, reason)
    is PresentationAiError.BarcodeNotFound -> stringResource(R.string.error_barcode_not_found, barcode)
    is PresentationAiError.InvalidBarcode -> stringResource(R.string.error_invalid_barcode, rawBarcode)
    is PresentationAiError.ValidationError -> message
    is PresentationAiError.Unexpected -> message
}

@Composable
fun WeeklyReportError.toLocalizedMessage(): String = when (this) {
    is WeeklyReportError.MissingApiKey -> stringResource(R.string.error_missing_api_key)
    is WeeklyReportError.InvalidApiKey -> stringResource(R.string.error_invalid_api_key, provider.name)
    is WeeklyReportError.QuotaOrBalanceExceeded -> stringResource(R.string.error_quota_exceeded, provider.name)
    is WeeklyReportError.NetworkUnavailable -> stringResource(R.string.error_network_unavailable)
    is WeeklyReportError.Timeout -> stringResource(R.string.error_timeout)
    is WeeklyReportError.ProviderServerError -> stringResource(R.string.error_server, provider.name, httpStatus)
    is WeeklyReportError.InvalidAiResponse -> stringResource(R.string.error_invalid_response, reason)
    is WeeklyReportError.ValidationError -> message
    is WeeklyReportError.Unexpected -> message
}
