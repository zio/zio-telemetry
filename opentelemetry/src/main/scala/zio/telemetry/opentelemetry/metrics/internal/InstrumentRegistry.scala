package zio.telemetry.opentelemetry.metrics.internal

import io.opentelemetry.api
import zio._
import zio.metrics.{MetricKey, MetricKeyType}
import zio.telemetry.opentelemetry.metrics.{Counter, Histogram}

import java.util.concurrent.ConcurrentHashMap

trait InstrumentRegistry {

  def getCounter(key: MetricKey.Counter): Counter[Double]

  def getFrequencyCounter(key: MetricKey.Frequency): Counter[Long]

  def getHistogram(key: MetricKey.Histogram): Histogram[Double]

  def getGauge(key: MetricKey.Gauge): AtomicDouble

  private[opentelemetry] def boundCounter(key: MetricKey.Counter): BoundInstrument[Double] =
    new BoundInstrument(getCounter(key), attributes(key.tags))

  private[opentelemetry] def boundFrequency(key: MetricKey.Frequency, bucket: String): BoundInstrument[Long] =
    new BoundInstrument(getFrequencyCounter(key), frequencyAttributes(key, bucket))

  private[opentelemetry] def boundHistogram(key: MetricKey.Histogram): BoundInstrument[Double] =
    new BoundInstrument(getHistogram(key), attributes(key.tags))

}

/**
 * An instrument with the attributes of one ZIO metric key (and frequency bucket), so recording builds nothing.
 */
private[opentelemetry] final class BoundInstrument[A](
  val instrument: Instrument[A],
  val attributes: api.common.Attributes
) {

  def record(value: A): Unit = instrument.record0(value, attributes)

}

private[opentelemetry] object InstrumentRegistry {

  def concurrent: URLayer[Instrument.Builder, InstrumentRegistry] =
    ZLayer(
      for {
        builder <- ZIO.service[Instrument.Builder]
      } yield new InstrumentRegistry {

        val map: ConcurrentHashMap[MetricKey[MetricKeyType], Instrument[?]] =
          new ConcurrentHashMap[MetricKey[MetricKeyType], Instrument[?]]()

        val gauges: ConcurrentHashMap[MetricKey.Gauge, AtomicDouble] =
          new ConcurrentHashMap[MetricKey.Gauge, AtomicDouble]()

        private val bound: ConcurrentHashMap[MetricKey[MetricKeyType], BoundInstrument[?]] =
          new ConcurrentHashMap[MetricKey[MetricKeyType], BoundInstrument[?]]()

        private val frequencies: ConcurrentHashMap[MetricKey.Frequency, FrequencyBuckets] =
          new ConcurrentHashMap[MetricKey.Frequency, FrequencyBuckets]()

        def getCounter(key: MetricKey.Counter): Counter[Double] =
          getOrCreateInstrument[Counter, Double](key)(builder.counterDouble(key.name, description = key.description))

        def getFrequencyCounter(key: MetricKey.Frequency): Counter[Long] =
          getOrCreateInstrument[Counter, Long](key)(builder.counterLong(key.name, description = key.description))

        def getHistogram(key: MetricKey.Histogram): Histogram[Double] =
          getOrCreateInstrument[Histogram, Double](key)(
            builder.histogramDouble(
              key.name,
              description = key.description,
              boundaries = Some(key.keyType.boundaries.values)
            )
          )

        def getGauge(key: MetricKey.Gauge): AtomicDouble =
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

        override private[opentelemetry] def boundCounter(key: MetricKey.Counter): BoundInstrument[Double] = {
          val existing = bound.get(key)

          if (existing ne null) {
            existing.asInstanceOf[BoundInstrument[Double]]
          } else {
            bound
              .computeIfAbsent(key, _ => new BoundInstrument(getCounter(key), attributes(key.tags)))
              .asInstanceOf[BoundInstrument[Double]]
          }
        }

        override private[opentelemetry] def boundHistogram(key: MetricKey.Histogram): BoundInstrument[Double] = {
          val existing = bound.get(key)

          if (existing ne null) {
            existing.asInstanceOf[BoundInstrument[Double]]
          } else {
            bound
              .computeIfAbsent(key, _ => new BoundInstrument(getHistogram(key), attributes(key.tags)))
              .asInstanceOf[BoundInstrument[Double]]
          }
        }

        override private[opentelemetry] def boundFrequency(
          key: MetricKey.Frequency,
          bucket: String
        ): BoundInstrument[Long] = {
          var buckets = frequencies.get(key)

          if (buckets eq null) {
            buckets = frequencies.computeIfAbsent(key, _ => new FrequencyBuckets(getFrequencyCounter(key)))
          }

          buckets.bound(key, bucket)
        }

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
    )

  /**
   * The counter of one frequency key, bound once per bucket value.
   */
  private final class FrequencyBuckets(counter: Counter[Long]) {

    private val buckets: ConcurrentHashMap[String, BoundInstrument[Long]] =
      new ConcurrentHashMap[String, BoundInstrument[Long]]()

    def bound(key: MetricKey.Frequency, bucket: String): BoundInstrument[Long] = {
      val existing = buckets.get(bucket)

      if (existing ne null) {
        existing
      } else {
        buckets.computeIfAbsent(bucket, _ => new BoundInstrument(counter, frequencyAttributes(key, bucket)))
      }
    }

  }

}
