// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

/** La petición no es un documento ePOS-Print válido (código `SchemaError`). */
class EposSchemaException(message: String, cause: Throwable? = null) : Exception(message, cause)
