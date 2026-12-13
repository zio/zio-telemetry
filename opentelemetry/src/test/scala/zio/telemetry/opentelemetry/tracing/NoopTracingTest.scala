package zio.telemetry.opentelemetry.tracing

import io.opentelemetry.api.trace.{Span, SpanContext}
import io.opentelemetry.context.Context
import io.opentelemetry.sdk.trace.SdkTracerProvider
import zio._
import zio.telemetry.opentelemetry.OpenTelemetry
import zio.telemetry.opentelemetry.baggage.Baggage
import zio.telemetry.opentelemetry.context.{ContextStorage, IncomingContextCarrier, OutgoingContextCarrier}
import zio.telemetry.opentelemetry.tracing.propagation.TraceContextPropagator
import zio.test.Assertion._
import zio.test._

import java.util.concurrent.atomic.AtomicInteger
import scala.collection.mutable

object NoopTracingTest extends ZIOSpecDefault {

  private val traceId     = "0af7651916cd43dd8448eb211c80319c"
  private val spanId      = "b7ad6b7169203331"
  private val traceparent = s"00-$traceId-$spanId-01"

  private def emptyCarrier = IncomingContextCarrier.default()

  private def isNoop(span: Span): Boolean =
    !span.isRecording && !span.getSpanContext.isValid

  private def currentSpanIsNoop(tracing: Tracing): UIO[Boolean] =
    tracing.getCurrentSpanUnsafe.map(isNoop)

  def spec: Spec[Any, Throwable] =
    suite("zio opentelemetry")(
      suite("no-op tracing")(
        runsEffectSpec,
        failureSpec,
        interruptionSpec,
        lazinessSpec,
        contextSpec
      )
    ).provide(
      OpenTelemetry.noop,
      OpenTelemetry.contextZIO,
      OpenTelemetry.tracing("NoopTracingTest"),
      OpenTelemetry.baggage()
    )

  private val runsEffectSpec =
    suite("runs the effect with a non-recording current span")(
      test("root") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          tracing.root("r")(currentSpanIsNoop(tracing).map(_ -> 1)).map(result => assertTrue(result == (true -> 1)))
        }
      },
      test("span") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          tracing.span("s")(currentSpanIsNoop(tracing).map(_ -> 1)).map(result => assertTrue(result == (true -> 1)))
        }
      },
      test("inSpan") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          tracing
            .inSpan(Span.getInvalid, "c")(currentSpanIsNoop(tracing).map(_ -> 1))
            .map(result => assertTrue(result == (true -> 1)))
        }
      },
      test("extractSpan") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          tracing
            .extractSpan(TraceContextPropagator.default, emptyCarrier, "e")(currentSpanIsNoop(tracing).map(_ -> 1))
            .map(result => assertTrue(result == (true -> 1)))
        }
      },
      test("spanScoped") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          ZIO.scoped[Any](tracing.spanScoped("s") *> currentSpanIsNoop(tracing)).map(result => assertTrue(result))
        }
      },
      test("spanUnsafe and extractSpanUnsafe") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          for {
            spanned                      <- tracing.spanUnsafe("s")
            (span, endSpan)               = spanned
            extracted                    <- tracing.extractSpanUnsafe(TraceContextPropagator.default, emptyCarrier, "e")
            (extractedSpan, endExtracted) = extracted
            _                            <- endExtracted *> endSpan
          } yield assertTrue(isNoop(span), isNoop(extractedSpan))
        }
      },
      test("aspects") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          import tracing.aspects._

          for {
            r <- ZIO.succeed(1) @@ root("r")
            s <- ZIO.succeed(2) @@ span("s")
            i <- ZIO.succeed(3) @@ inSpan(Span.getInvalid, "c")
            e <- ZIO.succeed(4) @@ extractSpan(TraceContextPropagator.default, emptyCarrier, "e")
          } yield assertTrue(r == 1, s == 2, i == 3, e == 4)
        }
      }
    )

  private val failureSpec =
    suite("propagates failures unchanged")(
      test("typed failure") {
        val boom = ZIO.fail("boom")
        ZIO.serviceWithZIO[Tracing] { tracing =>
          import tracing.aspects._

          for {
            s <- (boom @@ span("s")).exit
            r <- (boom @@ root("r")).exit
            i <- (boom @@ inSpan(Span.getInvalid, "c")).exit
            e <- (boom @@ extractSpan(TraceContextPropagator.default, emptyCarrier, "e")).exit
          } yield assert(s)(fails(equalTo("boom"))) &&
            assert(r)(fails(equalTo("boom"))) &&
            assert(i)(fails(equalTo("boom"))) &&
            assert(e)(fails(equalTo("boom")))
        }
      },
      test("defect") {
        val ex  = new RuntimeException("defect")
        val die = ZIO.die(ex)
        ZIO.serviceWithZIO[Tracing] { tracing =>
          import tracing.aspects._

          for {
            s <- (die @@ span("s")).exit
            r <- (die @@ root("r")).exit
          } yield assert(s)(dies(equalTo(ex))) && assert(r)(dies(equalTo(ex)))
        }
      }
    )

  private val interruptionSpec =
    suite("propagates interruption")(
      test("span and root") {
        def interruptedUnder(wrap: UIO[Unit] => UIO[Unit]) =
          for {
            started     <- Promise.make[Nothing, Unit]
            interrupted <- Promise.make[Nothing, Unit]
            fiber       <- wrap((started.succeed(()) *> ZIO.never).onInterrupt(interrupted.succeed(()))).fork
            _           <- started.await
            exit        <- fiber.interrupt
            done        <- interrupted.isDone
          } yield assertTrue(exit.isInterrupted, done)

        ZIO.serviceWithZIO[Tracing] { tracing =>
          import tracing.aspects._

          for {
            s <- interruptedUnder(_ @@ span("s"))
            r <- interruptedUnder(_ @@ root("r"))
          } yield s && r
        }
      },
      test("timeout") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          (ZIO.never @@ tracing.aspects.span("s")).timeout(10.millis).map(result => assertTrue(result.isEmpty))
        }
      } @@ TestAspect.withLiveClock
    )

  private def bodyRunsPerExecution(traced: AtomicInteger => UIO[Unit]) = {
    val calls  = new AtomicInteger(0)
    val effect = traced(calls)
    val before = calls.get()
    (effect *> effect).as(assertTrue(before == 0, calls.get() == 2))
  }

  private val lazinessSpec =
    suite("evaluates the body when the effect runs")(
      test("root") {
        ZIO.serviceWithZIO[Tracing](tracing =>
          bodyRunsPerExecution(calls => tracing.root("r") { calls.incrementAndGet(); ZIO.unit })
        )
      },
      test("inSpan") {
        ZIO.serviceWithZIO[Tracing](tracing =>
          bodyRunsPerExecution(calls => tracing.inSpan(Span.getInvalid, "c") { calls.incrementAndGet(); ZIO.unit })
        )
      },
      test("span") {
        ZIO.serviceWithZIO[Tracing](tracing =>
          bodyRunsPerExecution(calls => tracing.span("s") { calls.incrementAndGet(); ZIO.unit })
        )
      },
      test("extractSpan") {
        ZIO.serviceWithZIO[Tracing](tracing =>
          bodyRunsPerExecution(calls =>
            tracing.extractSpan(TraceContextPropagator.default, emptyCarrier, "e") { calls.incrementAndGet(); ZIO.unit }
          )
        )
      }
    )

  private val contextSpec =
    suite("context")(
      test("a remote parent passes through") {
        ZIO.serviceWithZIO[Tracing] { tracing =>
          val incoming = IncomingContextCarrier.default(mutable.Map("traceparent" -> traceparent))
          val outgoing = mutable.Map.empty[String, String]
          tracing
            .extractSpan(TraceContextPropagator.default, incoming, "e") {
              tracing.span("s") {
                tracing.injectSpan(TraceContextPropagator.default, OutgoingContextCarrier.default(outgoing)) *>
                  tracing.getCurrentSpanUnsafe
              }
            }
            .map { span =>
              val spanContext: SpanContext = span.getSpanContext
              assertTrue(
                !span.isRecording,
                spanContext.getTraceId == traceId,
                spanContext.getSpanId == spanId,
                outgoing.get("traceparent").contains(traceparent)
              )
            }
        }
      },
      test("baggage set inside a span is discarded when the span ends") {
        for {
          tracing <- ZIO.service[Tracing]
          baggage <- ZIO.service[Baggage]
          span    <- tracing.span("s")(baggage.set("k", "v")) *> baggage.get("k")
          root    <- tracing.root("r")(baggage.set("k", "v")) *> baggage.get("k")
          scoped  <- ZIO.scoped[Any](tracing.spanScoped("s") *> baggage.set("k", "v")) *> baggage.get("k")
          unsafe  <- tracing.spanUnsafe("s").flatMap { case (_, end) => baggage.set("k", "v") *> end } *>
                       baggage.get("k")
        } yield assertTrue(span.isEmpty, root.isEmpty, scoped.isEmpty, unsafe.isEmpty)
      },
      test("baggage is kept by span and reset by root and inSpan") {
        for {
          tracing <- ZIO.service[Tracing]
          baggage <- ZIO.service[Baggage]
          _       <- baggage.set("k", "v")
          span    <- tracing.span("s")(baggage.get("k"))
          root    <- tracing.root("r")(baggage.get("k"))
          inSpan  <- tracing.inSpan(Span.getInvalid, "c")(baggage.get("k"))
          _       <- baggage.remove("k")
        } yield assertTrue(span.contains("v"), root.isEmpty, inSpan.isEmpty)
      },
      test("a recording span of another OpenTelemetry instance is shadowed") {
        ZIO.scoped[Tracing & ContextStorage] {
          for {
            provider   <- ZIO.fromAutoCloseable(ZIO.succeed(SdkTracerProvider.builder().build()))
            tracing    <- ZIO.service[Tracing]
            ctxStorage <- ZIO.service[ContextStorage]
            recording   = provider.get("other").spanBuilder("p").startSpan()
            parentCtx   = Context.root().`with`(recording)
            inSpan     <- ctxStorage.locally(parentCtx)(tracing.span("s")(tracing.getCurrentSpanUnsafe))
            inScoped   <- ctxStorage.locally(parentCtx)(
                            ZIO.scoped[Any](tracing.spanScoped("s") *> tracing.getCurrentSpanUnsafe)
                          )
            _          <- ZIO.succeed(recording.end())
          } yield assertTrue(
            !inSpan.isRecording,
            inSpan.getSpanContext == recording.getSpanContext,
            !inScoped.isRecording,
            inScoped.getSpanContext == recording.getSpanContext
          )
        }
      }
    )

}
