package com.eastwest.hospicecare.ui.common

import com.eastwest.hospicecare.domain.ValidationResult

/** The error text to show under a field, or null when the input is valid. */
fun ValidationResult.errorOrNull(): String? = (this as? ValidationResult.Invalid)?.message
