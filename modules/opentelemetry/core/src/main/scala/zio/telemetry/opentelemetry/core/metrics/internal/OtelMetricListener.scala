package zio.telemetry.opentelemetry.core.metrics.internal

import zio.Unsafe
import zio.metrics.{MetricKey, MetricKeyType, MetricListener}

import java.time.Instant

private[opentelemetry] object OtelMetricListener {

  def zioMetrics(registry: InstrumentRegistry): MetricListener =
    new MetricListener {

      override def modifyGauge(key: MetricKey[MetricKeyType.Gauge], value: Double)(implicit unsafe: Unsafe): Unit =
        registry.getObservableGauge(key).incrementBy(value)

      override def updateGauge(key: MetricKey[MetricKeyType.Gauge], value: Double)(implicit unsafe: Unsafe): Unit =
        registry.boundGauge(key).record(value)

      override def updateHistogram(key: MetricKey[MetricKeyType.Histogram], value: Double)(implicit
        unsafe: Unsafe
      ): Unit =
        registry.boundHistogram(key).record(value)

      override def updateCounter(key: MetricKey[MetricKeyType.Counter], value: Double)(implicit
        unsafe: Unsafe
      ): Unit =
        registry.boundCounter(key).record(value.toLong)

      override def updateFrequency(key: MetricKey[MetricKeyType.Frequency], value: String)(implicit
        unsafe: Unsafe
      ): Unit =
        registry.boundFrequency(key, value).record(1L)

      // TODO: implement. One of the candidates to look at for inspiration is the micrometer library.
      override def updateSummary(key: MetricKey[MetricKeyType.Summary], value: Double, instant: Instant)(implicit
        unsafe: Unsafe
      ): Unit =
        ()

    }

}
