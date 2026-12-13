package zio.telemetry.opentelemetry.core.trace

import io.opentelemetry.api.trace.{Span => JSpan, SpanContext, TraceFlags, TraceState}
import io.opentelemetry.context.Context
import io.opentelemetry.sdk.trace.SdkTracerProvider
import zio._
import zio.telemetry.opentelemetry.OpenTelemetry
import zio.telemetry.opentelemetry.core.{OpenTelemetry => CoreOpenTelemetry}
import zio.test.Assertion._
import zio.test._

import java.util.concurrent.atomic.AtomicInteger

object NoopTracerTest extends ZIOSpecDefault {

  private val parentSpanContext: SpanContext =
    SpanContext.create(
      "0af7651916cd43dd8448eb211c80319c",
      "b7ad6b7169203331",
      TraceFlags.getSampled,
      TraceState.getDefault
    )

  private def isNoop(span: Span): Boolean =
    !span.unsafe.asJava.isRecording && !span.context.isValid

  def spec: Spec[Any, Throwable] =
    suite("zio opentelemetry")(
      suite("no-op tracer")(
        runsEffectSpec,
        failureSpec,
        interruptionSpec,
        lazinessSpec,
        contextSpec
      )
    ).provide(OpenTelemetry.noop(), OpenTelemetry.tracer("NoopTracerTest"))

  private val runsEffectSpec =
    suite("runs the effect with a non-recording span")(
      test("root") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          tracer.root("r")(span => ZIO.succeed(isNoop(span) -> 1)).map(result => assertTrue(result == (true -> 1)))
        }
      },
      test("span") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          tracer.span("s")(span => ZIO.succeed(isNoop(span) -> 1)).map(result => assertTrue(result == (true -> 1)))
        }
      },
      test("continueSpan") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          tracer
            .continueSpan(Span.make(JSpan.getInvalid()), "c")(span => ZIO.succeed(isNoop(span) -> 1))
            .map(result => assertTrue(result == (true -> 1)))
        }
      },
      test("spanScoped") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          ZIO.scoped[Any](tracer.spanScoped("s")).map(span => assertTrue(isNoop(span)))
        }
      },
      test("spanUnmanaged") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          for {
            span <- tracer.spanUnmanaged("s")
            _    <- span.setAttribute("k", "v") *> span.end
          } yield assertTrue(isNoop(span))
        }
      },
      test("aspects") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          for {
            root     <- ZIO.succeed(1) @@ tracer.aspects.root("r")
            span     <- ZIO.succeed(2) @@ tracer.aspects.span("s")
            continue <- ZIO.succeed(3) @@ tracer.aspects.continueSpan(Span.make(JSpan.getInvalid()), "c")
          } yield assertTrue(root == 1, span == 2, continue == 3)
        }
      }
    )

  private val failureSpec =
    suite("propagates failures unchanged")(
      test("typed failure") {
        val boom = ZIO.fail("boom")
        ZIO.serviceWithZIO[Tracer] { tracer =>
          for {
            span     <- (boom @@ tracer.aspects.span("s")).exit
            root     <- (boom @@ tracer.aspects.root("r")).exit
            continue <- (boom @@ tracer.aspects.continueSpan(Span.make(JSpan.getInvalid()), "c")).exit
          } yield assert(span)(fails(equalTo("boom"))) &&
            assert(root)(fails(equalTo("boom"))) &&
            assert(continue)(fails(equalTo("boom")))
        }
      },
      test("defect") {
        val ex  = new RuntimeException("defect")
        val die = ZIO.die(ex)
        ZIO.serviceWithZIO[Tracer] { tracer =>
          for {
            span <- (die @@ tracer.aspects.span("s")).exit
            root <- (die @@ tracer.aspects.root("r")).exit
          } yield assert(span)(dies(equalTo(ex))) && assert(root)(dies(equalTo(ex)))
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

        ZIO.serviceWithZIO[Tracer] { tracer =>
          for {
            span <- interruptedUnder(_ @@ tracer.aspects.span("s"))
            root <- interruptedUnder(_ @@ tracer.aspects.root("r"))
          } yield span && root
        }
      },
      test("timeout") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          (ZIO.never @@ tracer.aspects.span("s")).timeout(10.millis).map(result => assertTrue(result.isEmpty))
        }
      } @@ TestAspect.withLiveClock
    )

  private def bodyRunsPerExecution(traced: (Span => UIO[Unit]) => UIO[Unit]) = {
    val calls  = new AtomicInteger(0)
    val effect = traced { _ => calls.incrementAndGet(); ZIO.unit }
    val before = calls.get()
    (effect *> effect).as(assertTrue(before == 0, calls.get() == 2))
  }

  private val lazinessSpec =
    suite("evaluates the body when the effect runs")(
      test("root") {
        ZIO.serviceWithZIO[Tracer](tracer => bodyRunsPerExecution(tracer.root("r")(_)))
      },
      test("continueSpan") {
        ZIO.serviceWithZIO[Tracer](tracer =>
          bodyRunsPerExecution(tracer.continueSpan(Span.make(JSpan.getInvalid()), "c")(_))
        )
      },
      test("span") {
        ZIO.serviceWithZIO[Tracer](tracer => bodyRunsPerExecution(tracer.span("s")(_)))
      }
    )

  private val contextSpec =
    suite("context")(
      test("a child span keeps the parent's span context") {
        ZIO.serviceWithZIO[Tracer] { tracer =>
          val parent = Span.make(JSpan.wrap(parentSpanContext))
          tracer
            .continueSpan(parent, "c")(_ => tracer.span("s")(span => ZIO.succeed(span.context -> span.unsafe.asJava)))
            .map { case (context, span) => assertTrue(context == parentSpanContext, !span.isRecording) }
        }
      },
      test("baggage is kept by span and reset by root and continueSpan") {
        for {
          tracer   <- ZIO.service[Tracer]
          baggage  <- ZIO.serviceWith[CoreOpenTelemetry](_.baggage)
          span     <- baggage.set("k", "v")(tracer.span("s")(_ => baggage.get("k")))
          root     <- baggage.set("k", "v")(tracer.root("r")(_ => baggage.get("k")))
          continue <-
            baggage.set("k", "v")(tracer.continueSpan(Span.make(JSpan.getInvalid()), "c")(_ => baggage.get("k")))
        } yield assertTrue(span.contains("v"), root.isEmpty, continue.isEmpty)
      },
      test("a recording span of another OpenTelemetry instance is shadowed") {
        ZIO.scoped[Tracer & CoreOpenTelemetry] {
          for {
            provider   <- ZIO.fromAutoCloseable(ZIO.succeed(SdkTracerProvider.builder().build()))
            tracer     <- ZIO.service[Tracer]
            ctxStorage <- ZIO.serviceWith[CoreOpenTelemetry](_.unsafe.getCtxStorage)
            recording   = provider.get("other").spanBuilder("p").startSpan()
            parentCtx   = Context.root().`with`(recording)
            inSpan     <- ctxStorage.locally(parentCtx)(tracer.span("s")(_ => tracer.unmanagedScopeTotal(JSpan.current())))
            inScoped   <- ctxStorage.locally(parentCtx)(
                            ZIO.scoped[Any](tracer.spanScoped("s") *> tracer.unmanagedScopeTotal(JSpan.current()))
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
