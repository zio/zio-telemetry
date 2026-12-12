package zio.telemetry.opentelemetry.core.metrics.internal

import zio.metrics.{MetricKey, MetricKeyType}
import zio.telemetry.opentelemetry.core.metrics.{Counter, Gauge, Histogram}

import java.util.concurrent.ConcurrentHashMap

trait InstrumentRegistry {

  def getCounter(key: MetricKey.Counter): Counter[Double]

  def getFrequencyCounter(key: MetricKey.Frequency): Counter[Long]

  def getGauge(key: MetricKey.Gauge): Gauge[Double]

  def getHistogram(key: MetricKey.Histogram): Histogram[Double]

  def getObservableGauge(key: MetricKey.Gauge): AtomicDouble

}

private[opentelemetry] object InstrumentRegistry {

  def concurrent(builder: Instrument.Builder): InstrumentRegistry =
    new InstrumentRegistry {

      val map: ConcurrentHashMap[MetricKey[MetricKeyType], Instrument[?]] =
        new ConcurrentHashMap[MetricKey[MetricKeyType], Instrument[?]]()

      val gauges: ConcurrentHashMap[MetricKey.Gauge, AtomicDouble] =
        new ConcurrentHashMap[MetricKey.Gauge, AtomicDouble]()

      def getCounter(key: MetricKey.Counter): Counter[Double] =
        getOrCreateInstrument[Counter, Double](key)(builder.counterDouble(key.name, description = key.description))

      def getFrequencyCounter(key: MetricKey.Frequency): Counter[Long] =
        getOrCreateInstrument[Counter, Long](key)(builder.counterLong(key.name, description = key.description))

      def getGauge(key: MetricKey.Gauge): Gauge[Double] =
        getOrCreateInstrument[Gauge, Double](key)(builder.gaugeDouble(key.name, description = key.description))

      def getHistogram(key: MetricKey.Histogram): Histogram[Double] =
        getOrCreateInstrument[Histogram, Double](key)(
          builder.histogramDouble(
            key.name,
            description = key.description,
            boundaries = Some(key.keyType.boundaries.values)
          )
        )

      def getObservableGauge(key: MetricKey.Gauge): AtomicDouble =
        gauges.computeIfAbsent(
          key,
          { gaugeKey =>
            val ref = AtomicDouble(0)

            val _ = builder.observableGaugeDouble(gaugeKey.name, description = gaugeKey.description) { om =>
              om.record0(ref.get(), attributes(gaugeKey.tags))
            }

            ref
          }
        )

      private def getOrCreateInstrument[I[_] <: Instrument[?], A](
        key: MetricKey[MetricKeyType]
      )(build: => I[A]): I[A] = {
        var value = map.get(key)

        if (value eq null) {
          val counter = build
          map.putIfAbsent(key, counter)
          value = map.get(key)
        }

        value.asInstanceOf[I[A]]
      }

    }

}
