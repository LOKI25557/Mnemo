package com.mnemo.app.feature.observability

object FlavorTelemetryTransportFactory {
    fun create(): TelemetryUploadTransport = OfflineNoOpTelemetryTransport()
}
