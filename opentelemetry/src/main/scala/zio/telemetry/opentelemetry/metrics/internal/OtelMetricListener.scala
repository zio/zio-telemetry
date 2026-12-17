package zio.telemetry.opentelemetry.metrics.internal

import zio.metrics.{MetricKey, MetricKeyType, MetricListener}
import zio.{Unsafe, _}

import java.time.Instant

private[opentelemetry] object OtelMetricListener {

  def zioMetrics: URLayer[InstrumentRegistry, MetricListener] =
    ZLayer(
      for {
        registry <- ZIO.service[InstrumentRegistry]
      } yield new MetricListener {

        override def modifyGauge(key: MetricKey[MetricKeyType.Gauge], value: Double)(implicit unsafe: Unsafe): Unit =
          registry.getGauge(key).incrementBy(value)

        override def updateGauge(key: MetricKey[MetricKeyType.Gauge], value: Double)(implicit unsafe: Unsafe): Unit =
          registry.getGauge(key).set(value)

        override def updateHistogram(key: MetricKey[MetricKeyType.Histogram], value: Double)(implicit
          unsafe: Unsafe
        ): Unit =
          registry.getHistogram(key).record(value)

        override def updateCounter(key: MetricKey[MetricKeyType.Counter], value: Double)(implicit
          unsafe: Unsafe
        ): Unit =
          registry.getCounter(key).record(value)

        override def updateFrequency(key: MetricKey[MetricKeyType.Frequency], value: String)(implicit
          unsafe: Unsafe
        ): Unit =
          registry.getFrequencyCounter(key, value).record(1L)

        // TODO: implement. One of the candidates to look at for inspiration is the micrometer library.
        override def updateSummary(key: MetricKey[MetricKeyType.Summary], value: Double, instant: Instant)(implicit
          unsafe: Unsafe
        ): Unit =
          ()

      }
    )

}
