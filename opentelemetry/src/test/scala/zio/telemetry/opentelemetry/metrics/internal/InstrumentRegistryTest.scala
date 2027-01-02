package zio.telemetry.opentelemetry.metrics.internal

import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader
import zio._
import zio.metrics.MetricKey
import zio.metrics.MetricKeyType.Histogram.Boundaries
import zio.telemetry.opentelemetry.common.{Attribute, Attributes}
import zio.telemetry.opentelemetry.context.ContextStorage
import zio.telemetry.opentelemetry.metrics.MeterTest
import zio.test.{TestEnvironment, ZIOSpecDefault, _}

import scala.jdk.CollectionConverters._

object InstrumentRegistryTest extends ZIOSpecDefault {

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("zio opentelemetry")(
      suite("InstrumentRegistry")(
        test("binds a counter once per key") {
          val key = MetricKey.counter("test_bound_counter").tagged("env", "test")

          ZIO.serviceWith[InstrumentRegistry] { registry =>
            val first = registry.getCounter(key)

            assertTrue(
              first eq registry.getCounter(key),
              first.attributes == Attributes(Attribute.string("env", "test"))
            )
          }
        },
        test("binds a histogram once per key") {
          val key = MetricKey.histogram("test_bound_histogram", Boundaries.fromChunk(Chunk(1.0)))

          ZIO.serviceWith[InstrumentRegistry] { registry =>
            val first = registry.getHistogram(key)

            assertTrue(
              first eq registry.getHistogram(key),
              first.attributes == Attributes.empty
            )
          }
        },
        test("binds one frequency counter per key and its attributes once per bucket") {
          val key = MetricKey.frequency("test_bound_frequency").tagged("env", "test")

          def bucket(value: String) = Attributes(Attribute.string("env", "test"), Attribute.string("bucket", value))

          ZIO.serviceWith[InstrumentRegistry] { registry =>
            val hit  = registry.getFrequencyCounter(key, "hit")
            val miss = registry.getFrequencyCounter(key, "miss")

            assertTrue(
              hit eq registry.getFrequencyCounter(key, "hit"),
              hit ne miss,
              hit.instrument eq miss.instrument,
              hit.attributes == bucket("hit"),
              miss.attributes == bucket("miss")
            )
          }
        },
        test("creates a gauge once per key") {
          val key = MetricKey.gauge("test_registry_gauge").tagged("env", "test")

          for {
            reader   <- ZIO.service[InMemoryMetricReader]
            registry <- ZIO.service[InstrumentRegistry]
          } yield {
            registry.getGauge(key).set(1.0)
            registry.getGauge(key).incrementBy(2.0)

            val metric = reader.collectAllMetrics().asScala.find(_.getName == "test_registry_gauge").get
            val points = metric.getDoubleGaugeData.getPoints.asScala.map(p => p.getAttributes -> p.getValue).toList

            assertTrue(points == List(Attributes(Attribute.string("env", "test")) -> 3.0))
          }
        }
      ).provide(
        MeterTest.inMemoryMetricReaderLayer,
        MeterTest.meterLayer(),
        ContextStorage.fiberRef,
        InstrumentRegistry.concurrent
      )
    )

}
