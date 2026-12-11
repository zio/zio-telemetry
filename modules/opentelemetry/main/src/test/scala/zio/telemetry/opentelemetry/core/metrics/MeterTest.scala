package zio.telemetry.opentelemetry.core.metrics

import io.opentelemetry.sdk.metrics.SdkMeterProvider
import zio._
import zio.metrics.MetricKeyType.Histogram.Boundaries
import zio.metrics.{Metric, MetricKey}
import zio.telemetry.opentelemetry.core.common.{Attribute, Attributes}
import zio.telemetry.opentelemetry.core.context.internal.ContextStorage
import zio.telemetry.opentelemetry.core.metrics.internal.{Instrument, InstrumentRegistry}
import zio.telemetry.opentelemetry.testkit.OpenTelemetryTestkit
import zio.telemetry.opentelemetry.testkit.metrics.MeterTestkit
import zio.telemetry.opentelemetry.testkit.trace.TracerTestkit
import zio.telemetry.opentelemetry.{OpenTelemetry, core, testkit}
import zio.test.{TestEnvironment, ZIOSpecDefault, _}

import java.time.temporal.ChronoUnit

object MeterTest extends ZIOSpecDefault {

  val instrumentationScopeName = "MeterTest"

  val otelLayer: RLayer[MeterTestkit & ContextStorage, core.OpenTelemetry] = {
    val meterProvider = ZLayer {
      for {
        meterTestkit <- ZIO.service[MeterTestkit]
      } yield meterTestkit.unsafe.getMeterProvider
    }

    meterProvider.flatMap { env =>
      OpenTelemetryTestkit.sdk(meterProvider = env.getDynamic[SdkMeterProvider])
    }
  }

  val observableRefLayer: ULayer[Ref[Long]] =
    ZLayer(
      for {
        ref <- Ref.make(0L)
        _   <- ref
                 .update(_ + 1)
                 .repeat[Any, Long](Schedule.spaced(1.second))
                 .forkDaemon
      } yield ref
    )

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("zio opentelemetry")(
      suite("Meter")(
        normalSpec,
        contextualSpec,
        logAnnotatedSpec,
        zioMetricsSpec,
        instrumentRegistrySpec
      )
    )

  private val normalSpec =
    suite("normal")(
      test("counter") {

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          meter        <- meterTestkit.getMeter(instrumentationScopeName)
          counter       = meter.counter("test_counter")
          attributes    = Attributes(Attribute.long("attr_counter", 3L))
          _            <- counter.add(12, attributes)
          _            <- counter.inc(attributes)
          metric       <- meterTestkit.collectCounterMetrics.map(_.head)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == 13L,
          metricPoint.attributes == testkit.common.Attributes(attributes)
        )
      },
      test("upDownCounter") {
        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          meter        <- meterTestkit.getMeter(instrumentationScopeName)
          counter       = meter.upDownCounter("test_up_down_counter")
          attributes    = Attributes(Attribute.boolean("attr_up_down_counter", value = false))
          _            <- counter.add(5, attributes)
          _            <- counter.inc(attributes)
          _            <- counter.dec(attributes)
          _            <- counter.dec(attributes)
          metric       <- meterTestkit.collectCounterMetrics.map(_.head)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == 4L,
          metricPoint.attributes == testkit.common.Attributes(attributes)
        )
      },
      test("gauge") {
        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          meter        <- meterTestkit.getMeter(instrumentationScopeName)
          gauge         = meter.gauge("test_gauge")
          attributes    = Attributes(Attribute.boolean("attr_gauge", value = false))
          _            <- gauge.set(10.0, attributes)
          _            <- gauge.set(20.0, attributes)
          _            <- gauge.set(-5.6, attributes)
          metric       <- meterTestkit.collectGaugeMetrics.map(_.head)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == -5.6,
          metricPoint.attributes == testkit.common.Attributes(attributes)
        )
      },
      test("histogram") {
        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          meter        <- meterTestkit.getMeter(instrumentationScopeName)
          histogram     = meter.histogram("test_histogram")
          attributes    = Attributes(Attribute.double("attr_historgram", 12.3))
          _            <- histogram.record(2.1, attributes)
          _            <- histogram.record(3.3, attributes)
          metric       <- meterTestkit.collectHistogramMetrics.map(_.head)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.sum == 5.4,
          metricPoint.min == 2.1,
          metricPoint.max == 3.3,
          metricPoint.count == 2,
          metricPoint.attributes == testkit.common.Attributes(attributes)
        )
      },
      test("observableCounter") {
        ZIO.scoped(
          for {
            meterTestkit <- ZIO.service[MeterTestkit]
            meter        <- meterTestkit.getMeter(instrumentationScopeName)
            ref          <- ZIO.service[Ref[Long]]
            _            <- meter.observableCounter("obs") { om =>
                              for {
                                v <- ref.get
                                _ <- om.record(v)
                              } yield ()
                            }
            _            <- TestClock.adjust(13.seconds)
            metric       <- meterTestkit.collectCounterMetrics.map(_.head)
            metricPoint   = metric.points.head
          } yield assertTrue(metricPoint.value == 14L)
        )
      },
      test("zio log annotations are not included when turned off") {
        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          meter        <- meterTestkit.getMeter(instrumentationScopeName)
          counter       = meter.counter("test_counter")
          _            <- ZIO.logAnnotate("zio", "annotation") {
                            counter.inc()
                          }
          metric       <- meterTestkit.collectCounterMetrics.map(_.head)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == 1L,
          metricPoint.attributes == testkit.common.Attributes(Attributes.empty)
        )
      }
    ).provide(MeterTestkit.inMemory, OpenTelemetryTestkit.ctxStorageZioFiberRef, observableRefLayer)

  private val contextualSpec =
    suite("contextual")(
      test("counter") {
        for {
          meterTestkit  <- ZIO.service[MeterTestkit]
          tracerTestkit <- ZIO.service[TracerTestkit]
          meter         <- meterTestkit.getMeter(instrumentationScopeName)
          tracer        <- tracerTestkit.getTracer(instrumentationScopeName)
          counter        = meter.counter("test_counter")
          _             <- counter.inc() @@ tracer.aspects.span("counter_span")
          span          <- tracerTestkit.getFinishedSpans.map(_.head)
          metric        <- meterTestkit.collectCounterMetrics.map(_.head)
          metricPoint    = metric.points.head
          metricExemplar = metricPoint.exemplars.head
        } yield assertTrue(
          metricExemplar.spanContext.spanId == span.spanId,
          metricExemplar.spanContext.traceId == span.traceId
        )

      }
    ).provide(MeterTestkit.inMemory, TracerTestkit.inMemory, OpenTelemetryTestkit.ctxStorageZioFiberRef)

  private val logAnnotatedSpec =
    suite("log annotated")(
      test("new attributes") {
        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          meter        <- meterTestkit.getMeter(instrumentationScopeName, logAnnotated = true)
          counter       = meter.counter("test_counter")
          _            <- ZIO.logAnnotate("zio", "annotation") {
                            counter.inc()
                          }
          metric       <- meterTestkit.collectCounterMetrics.map(_.head)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == 1L,
          metricPoint.attributes == testkit.common.Attributes(Attributes(Attribute.string("zio", "annotation")))
        )

      },
      test("instrumented attributes override log annotated") {
        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          meter        <- meterTestkit.getMeter(instrumentationScopeName, logAnnotated = true)
          counter       = meter.counter("test_counter")
          _            <- ZIO.logAnnotate("zio", "annotation") {
                            counter.inc(Attributes(Attribute.string("zio", "annotation2")))
                          }
          metric       <- meterTestkit.collectCounterMetrics.map(_.head)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == 1L,
          metricPoint.attributes == testkit.common.Attributes(Attributes(Attribute.string("zio", "annotation2")))
        )
      }
    ).provide(MeterTestkit.inMemory, OpenTelemetryTestkit.ctxStorageZioFiberRef)

  private val zioMetricsSpec =
    suite("ZIO metrics integration")(
      test("counter") {
        val counter = Metric.counter("test_counter").tagged("zio", "counter")

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- counter.incrementBy(3L)
          metric       <- meterTestkit.collectCounterMetrics.map(_.find(_.name == "test_counter").get)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == 3,
          metricPoint.attributes == testkit.common.Attributes(Attributes(Attribute.string("zio", "counter")))
        )
      },
      test("gauge") {
        val gauge = Metric.gauge("test_gauge").tagged("zio", "gauge")

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- gauge.set(10.2)
          metric       <- meterTestkit.collectGaugeMetrics.map(_.find(_.name == "test_gauge").get)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.value == 10.2,
          metricPoint.attributes == testkit.common.Attributes(Attributes(Attribute.string("zio", "gauge")))
        )
      },
      test("histogram") {
        val histogram = Metric.histogram("test_histogram", Boundaries.fromChunk(Chunk(1, 2, 3)))

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- histogram.update(3.0)
          _            <- histogram.update(1.5)
          metric       <- meterTestkit.collectHistogramMetrics.map(_.find(_.name == "test_histogram").get)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.max == 3.0,
          metricPoint.min == 1.5,
          metricPoint.count == 2,
          metricPoint.boundaries == List(1.0, 2.0, 3.0)
        )
      },
      test("timer") {
        val timer = Metric.timer("test_timer", ChronoUnit.SECONDS, Chunk(1.0, 2.0, 3.0))

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- timer.update(Duration.fromSeconds(1))
          _            <- timer.update(Duration.fromSeconds(2))
          metric       <- meterTestkit.collectHistogramMetrics.map(_.find(_.name == "test_timer").get)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.max == 2,
          metricPoint.min == 1,
          metricPoint.count == 2,
          metricPoint.boundaries == List(1.0, 2.0, 3.0)
        )
      },
      test("repeated counter updates export the sum with the key's tags") {
        val counter = Metric.counter("test_tagged_counter").tagged("env", "test")

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- counter.increment.repeatN(2)
          metric       <- meterTestkit.collectCounterMetrics.map(_.find(_.name == "test_tagged_counter").get)
          points        = metric.points.map(p => p.attributes -> p.value)
        } yield assertTrue(points == List(testkit.common.Attributes(Attributes(Attribute.string("env", "test"))) -> 3L))
      },
      test("repeated frequency updates export one point per bucket with the key's tags") {
        val frequency = Metric.frequency("test_tagged_frequency").tagged("env", "test")

        def bucket(value: String) =
          testkit.common.Attributes(Attributes(Attribute.string("env", "test"), Attribute.string("bucket", value)))

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- frequency.update("hit").repeatN(1)
          _            <- frequency.update("miss")
          metric       <- meterTestkit.collectCounterMetrics.map(_.find(_.name == "test_tagged_frequency").get)
          points        = metric.points.map(p => p.attributes -> p.value).toMap
        } yield assertTrue(points == Map(bucket("hit") -> 2L, bucket("miss") -> 1L))
      },
      test("repeated gauge updates export the last value with the key's tags") {
        val gauge = Metric.gauge("test_tagged_gauge").tagged("env", "test")

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- gauge.set(1.0)
          _            <- gauge.set(2.0)
          metric       <- meterTestkit.collectGaugeMetrics.map(_.find(_.name == "test_tagged_gauge").get)
          points        = metric.points.map(p => p.attributes -> p.value)
        } yield assertTrue(
          points == List(testkit.common.Attributes(Attributes(Attribute.string("env", "test"))) -> 2.0)
        )
      },
      test("repeated histogram updates export every value with the key's tags") {
        val histogram =
          Metric.histogram("test_tagged_histogram", Boundaries.fromChunk(Chunk(1.0, 2.0))).tagged("env", "test")

        for {
          meterTestkit <- ZIO.service[MeterTestkit]
          _            <- histogram.update(1.5)
          _            <- histogram.update(2.5)
          metric       <- meterTestkit.collectHistogramMetrics.map(_.find(_.name == "test_tagged_histogram").get)
          metricPoint   = metric.points.head
        } yield assertTrue(
          metricPoint.count == 2L,
          metricPoint.sum == 4.0,
          metricPoint.attributes == testkit.common.Attributes(Attributes(Attribute.string("env", "test")))
        )
      }
    ).provide(
      MeterTestkit.inMemory,
      OpenTelemetryTestkit.ctxStorageZioFiberRef,
      otelLayer,
      OpenTelemetry.enableZioMetrics("MeterTest")
    )

  private val instrumentRegistryLayer: RLayer[MeterTestkit & ContextStorage, InstrumentRegistry] =
    ZLayer {
      for {
        meterTestkit <- ZIO.service[MeterTestkit]
        ctxStorage   <- ZIO.service[ContextStorage]
        jmeter       <- meterTestkit.unsafe.getMeter(instrumentationScopeName)
      } yield InstrumentRegistry.concurrent(Instrument.Builder.make(jmeter, ctxStorage))
    }

  private val instrumentRegistrySpec =
    suite("InstrumentRegistry")(
      test("binds a counter once per key") {
        val key = MetricKey.counter("test_bound_counter").tagged("env", "test")

        ZIO.serviceWith[InstrumentRegistry] { registry =>
          val first = registry.boundCounter(key)

          assertTrue(
            first eq registry.boundCounter(key),
            first.instrument eq registry.getCounter(key),
            first.attributes == Attributes(Attribute.string("env", "test"))
          )
        }
      },
      test("binds a gauge once per key") {
        val key = MetricKey.gauge("test_bound_gauge").tagged("env", "test")

        ZIO.serviceWith[InstrumentRegistry] { registry =>
          val first = registry.boundGauge(key)

          assertTrue(
            first eq registry.boundGauge(key),
            first.instrument eq registry.getGauge(key),
            first.attributes == Attributes(Attribute.string("env", "test"))
          )
        }
      },
      test("binds a histogram once per key") {
        val key = MetricKey.histogram("test_bound_histogram", Boundaries.fromChunk(Chunk(1.0)))

        ZIO.serviceWith[InstrumentRegistry] { registry =>
          val first = registry.boundHistogram(key)

          assertTrue(
            first eq registry.boundHistogram(key),
            first.instrument eq registry.getHistogram(key),
            first.attributes == Attributes.empty
          )
        }
      },
      test("binds one frequency counter per key and its attributes once per bucket") {
        val key = MetricKey.frequency("test_bound_frequency").tagged("env", "test")

        def bucket(value: String) = Attributes(Attribute.string("env", "test"), Attribute.string("bucket", value))

        ZIO.serviceWith[InstrumentRegistry] { registry =>
          val hit  = registry.boundFrequency(key, "hit")
          val miss = registry.boundFrequency(key, "miss")

          assertTrue(
            hit eq registry.boundFrequency(key, "hit"),
            hit ne miss,
            hit.instrument eq miss.instrument,
            hit.instrument eq registry.getCounter(MetricKey.counter("test_bound_frequency").tagged("env", "test")),
            hit.attributes == bucket("hit"),
            miss.attributes == bucket("miss")
          )
        }
      }
    ).provide(MeterTestkit.inMemory, OpenTelemetryTestkit.ctxStorageZioFiberRef, instrumentRegistryLayer)

}
