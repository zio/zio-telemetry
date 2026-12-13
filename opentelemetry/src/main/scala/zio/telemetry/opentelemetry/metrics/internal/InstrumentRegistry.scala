package zio.telemetry.opentelemetry.metrics.internal

import io.opentelemetry.api
import zio._
import zio.metrics.{MetricKey, MetricKeyType}
import zio.telemetry.opentelemetry.metrics.{Counter, Histogram}

import java.util.concurrent.ConcurrentHashMap
import java.util.function.{Function => JFunction}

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

        private val counters: ConcurrentHashMap[MetricKey.Counter, BoundInstrument[Double]] =
          new ConcurrentHashMap[MetricKey.Counter, BoundInstrument[Double]]()

        private val histograms: ConcurrentHashMap[MetricKey.Histogram, BoundInstrument[Double]] =
          new ConcurrentHashMap[MetricKey.Histogram, BoundInstrument[Double]]()

        private val frequencies: ConcurrentHashMap[MetricKey.Frequency, FrequencyBuckets] =
          new ConcurrentHashMap[MetricKey.Frequency, FrequencyBuckets]()

        private val bindCounter: JFunction[MetricKey.Counter, BoundInstrument[Double]] =
          key => new BoundInstrument(getCounter(key), attributes(key.tags))

        private val bindHistogram: JFunction[MetricKey.Histogram, BoundInstrument[Double]] =
          key => new BoundInstrument(getHistogram(key), attributes(key.tags))

        private val newFrequencyBuckets: JFunction[MetricKey.Frequency, FrequencyBuckets] =
          key => new FrequencyBuckets(key, getFrequencyCounter(key))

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

        override private[opentelemetry] def boundCounter(key: MetricKey.Counter): BoundInstrument[Double] =
          getOrCreateBoundInstrument(counters, key, bindCounter)

        override private[opentelemetry] def boundHistogram(key: MetricKey.Histogram): BoundInstrument[Double] =
          getOrCreateBoundInstrument(histograms, key, bindHistogram)

        override private[opentelemetry] def boundFrequency(
          key: MetricKey.Frequency,
          bucket: String
        ): BoundInstrument[Long] =
          getOrCreateBoundInstrument(frequencies, key, newFrequencyBuckets).bound(bucket)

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

        /**
         * `create` is built once by the caller, so a hit allocates nothing (a by-name argument would allocate a closure
         * per call). The `get` comes first because `computeIfAbsent` can lock the bin even when the key is present.
         */
        private def getOrCreateBoundInstrument[K, V <: AnyRef](
          cache: ConcurrentHashMap[K, V],
          key: K,
          create: JFunction[K, V]
        ): V = {
          val existing = cache.get(key)
          if (existing ne null) existing else cache.computeIfAbsent(key, create)
        }

        /**
         * The counter of one frequency key, bound once per bucket value.
         */
        private final class FrequencyBuckets(key: MetricKey.Frequency, counter: Counter[Long]) {

          private val buckets: ConcurrentHashMap[String, BoundInstrument[Long]] =
            new ConcurrentHashMap[String, BoundInstrument[Long]]()

          private val bind: JFunction[String, BoundInstrument[Long]] =
            bucket => new BoundInstrument(counter, frequencyAttributes(key, bucket))

          def bound(bucket: String): BoundInstrument[Long] =
            getOrCreateBoundInstrument(buckets, bucket, bind)

        }

      }
    )

}
