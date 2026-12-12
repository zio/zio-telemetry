package zio.telemetry.opentelemetry.example

import zio._
import zio.config.magnolia._
import zio.config.typesafe.TypesafeConfig
import zio.metrics.jvm.DefaultJvmMetrics
import zio.telemetry.opentelemetry.OpenTelemetry
import zio.telemetry.opentelemetry.core.metrics.Meter
import zio.telemetry.opentelemetry.example.config.AppConfig
import zio.telemetry.opentelemetry.example.http.{BackendHttpApp, BackendHttpServer}
import zio.telemetry.opentelemetry.example.otel.OtelSdk

object BackendApp extends ZIOAppDefault {

  private val configLayer = TypesafeConfig.fromResourcePath(descriptor[AppConfig])

  private val instrumentationScopeName = "zio.telemetry.opentelemetry.example.BackendApp"
  private val resourceName             = "opentelemetry-example-backend"

  val tickRefLayer: ULayer[Ref[Long]] =
    ZLayer(
      for {
        ref <- Ref.make(0L)
        _   <- ref
                 .update(_ + 1)
                 .repeat[Any, Long](Schedule.spaced(1.second))
                 .forkDaemon
      } yield ref
    )

  val globalTickCounterLayer: RLayer[Meter with Ref[Long], Unit] =
    ZLayer.scoped(
      for {
        meter <- ZIO.service[Meter]
        ref   <- ZIO.service[Ref[Long]]
        _     <- meter.observableCounterLong("tick_counter") { om =>
                   for {
                     tick <- ref.get
                     _    <- om.record(tick)
                   } yield ()
                 }
      } yield ()
    )

  override def run: Task[Nothing] =
    ZIO
      .serviceWithZIO[BackendHttpServer](_.start)
      .provide(
        configLayer,
        BackendHttpServer.live,
        BackendHttpApp.live,
        OtelSdk.custom(resourceName),
        OpenTelemetry.tracer(instrumentationScopeName),
        OpenTelemetry.meter(instrumentationScopeName),
        OpenTelemetry.installLogger(instrumentationScopeName),
        OpenTelemetry.enableZioMetrics(instrumentationScopeName),
        DefaultJvmMetrics.liveV2.unit,
        globalTickCounterLayer,
        tickRefLayer
      )

}
