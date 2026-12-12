package zio.telemetry.opentelemetry.example.http

import io.opentelemetry.api.trace.SpanKind
import zio._
import zio.http._
import zio.json.EncoderOps
import zio.telemetry.opentelemetry.core.OpenTelemetry
import zio.telemetry.opentelemetry.core.context.IncomingContextCarrier
import zio.telemetry.opentelemetry.core.metrics.{Counter, Meter}
import zio.telemetry.opentelemetry.core.trace.Tracer
import zio.telemetry.opentelemetry.example.http.{BackendStatus => ServiceStatus}

case class BackendHttpApp(openTelemetry: OpenTelemetry, tracer: Tracer, statusRequestsCounter: Counter[Long]) {

  def headersCarrier(initial: Headers): IncomingContextCarrier[Headers] =
    new IncomingContextCarrier[Headers] {
      override val kernel: Headers = initial

      override def getAllKeys(carrier: Headers): Iterable[String] =
        carrier.headers.map(_.headerName)

      override def getByKey(carrier: Headers, key: String): Option[String] =
        carrier.headers.get(key)

    }

  val routes: Routes[Any, Nothing] =
    Routes(
      Method.GET / "status" ->
        handler { request: Request =>
          val carrier = headersCarrier(request.headers)

          tracer.span("/status", SpanKind.SERVER) { span =>
            for {
              proxyBaggage <- openTelemetry.baggage.get("proxy-baggage")
              _            <- span.setAttribute("proxy-baggage", proxyBaggage.getOrElse("NO BAGGAGE"))
              _            <- span.addEvent("event from backend before response")
              response     <- ZIO.succeed(Response.json(ServiceStatus.up("backend").toJson))
              _            <- span.addEvent("event from backend after response")
              _            <- ZIO.logInfo("status processing finished on backend")
              _            <- statusRequestsCounter.inc()
            } yield response
          } @@ openTelemetry.aspects.continue(carrier)

        }
    )

}

object BackendHttpApp {

  val live: URLayer[OpenTelemetry with Tracer with Meter, BackendHttpApp] = {
    val counterLayer = ZLayer(ZIO.serviceWith[Meter](_.counterLong("status_requests_count")))

    counterLayer >>> ZLayer.fromFunction(BackendHttpApp.apply _)
  }

}
