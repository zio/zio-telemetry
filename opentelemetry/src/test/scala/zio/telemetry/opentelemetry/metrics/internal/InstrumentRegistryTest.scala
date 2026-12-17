package zio.telemetry.opentelemetry.metrics.internal

import zio._
import zio.metrics.MetricKey
import zio.metrics.MetricKeyType.Histogram.Boundaries
import zio.telemetry.opentelemetry.common.{Attribute, Attributes}
import zio.telemetry.opentelemetry.context.ContextStorage
import zio.telemetry.opentelemetry.metrics.MeterTest
import zio.test.{TestEnvironment, ZIOSpecDefault, _}

object InstrumentRegistryTest extends ZIOSpecDefault {

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("zio opentelemetry")(
      suite("InstrumentRegistry")(
        test("binds a counter once per key") {
          val key = MetricKey.counter("test_bound_counter").tagged("env", "test")

          ZIO.serviceWith[InstrumentRegistry] { registry =>
            val first  = registry.boundCounter(key)
            val second = registry.boundCounter(key)

            assertTrue(
              first eq second,
              first.instrument eq registry.getCounter(key),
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
              hit.instrument eq registry.getFrequencyCounter(key),
              hit.attributes == bucket("hit"),
              miss.attributes == bucket("miss")
            )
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
