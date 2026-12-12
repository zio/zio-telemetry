package zio.telemetry.opentelemetry.core.metrics

import zio._
import zio.telemetry.opentelemetry.core.metrics.internal.Instrument

/**
 * Provides instruments used to record measurements which are aggregated to metrics.
 *
 * @see
 *   <a
 *   href="https://github.com/open-telemetry/opentelemetry-specification/blob/main/specification/metrics/supplementary-guidelines.md#instrument-selection">Instrument
 *   Selection Guidelines </a>
 */
trait Meter {

  /**
   * Constructs a Counter instrument.
   *
   * @param name
   *   the name of the Counter. Instrument names must consist of 255 or fewer characters including alphanumeric, _, .,
   *   -, and start with a letter
   * @param unit
   *   instrument units must be 63 or fewer ASCII characters
   * @param description
   *   description is an optional free-form text provided by the author of the instrument. The API MUST treat it as an
   *   opaque string
   */
  def counter(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): Counter[Long] =
    counterLong(name, unit, description)

  /**
   * Constructs a UpDownCounter instrument.
   *
   * @param name
   *   the name of the Counter. Instrument names must consist of 255 or fewer characters including alphanumeric, _, .,
   *   -, and start with a letter
   * @param unit
   *   instrument units must be 63 or fewer ASCII characters
   * @param description
   *   description is an optional free-form text provided by the author of the instrument. The API MUST treat it as an
   *   opaque string
   */
  def upDownCounter(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): UpDownCounter[Long] =
    upDownCounterLong(name, unit, description)

  /**
   * Constructs a Gauge instrument.
   *
   * @param name
   *   the name of the Gauge. Instrument names must consist of 255 or fewer characters including alphanumeric, _, ., -,
   *   /, and start with a letter
   * @param unit
   *   The unit. Instrument units must be 63 or fewer ASCII characters
   * @param description
   *   description is an optional free-form text provided by the author of the instrument. The API MUST treat it as an
   *   opaque string
   */
  def gauge(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): Gauge[Double] =
    gaugeDouble(name, unit, description)

  /**
   * Constructs a Historgram instrument.
   *
   * @param name
   *   the name of the Counter. Instrument names must consist of 255 or fewer characters including alphanumeric, _, .,
   *   -, and start with a letter
   * @param unit
   *   instrument units must be 63 or fewer ASCII characters
   * @param description
   *   description is an optional free-form text provided by the author of the instrument. The API MUST treat it as an
   *   opaque string
   * @param boundaries
   *   the explicit bucket boundaries advice
   */
  def histogram(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None,
    boundaries: Option[Chunk[Double]] = None
  )(implicit trace: Trace): Histogram[Double] =
    histogramDouble(name, unit, description, boundaries)

  /**
   * Builds an Asynchronous Counter instrument with the given callback.
   *
   * @param name
   *   the name of the Counter. Instrument names must consist of 255 or fewer characters including alphanumeric, _, .,
   *   -, and start with a letter
   * @param unit
   *   instrument units must be 63 or fewer ASCII characters
   * @param description
   *   description is an optional free-form text provided by the author of the instrument. The API MUST treat it as an
   *   opaque string
   * @param callback
   *   callback which observes measurements when invoked
   */
  def observableCounter(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
    observableCounterLong(name, unit, description)(callback)

  /**
   * Builds an Asynchronous UpDownCounter instrument with the given callback.
   *
   * @param name
   *   the name of the Counter. Instrument names must consist of 255 or fewer characters including alphanumeric, _, .,
   *   -, and start with a letter
   * @param unit
   *   instrument units must be 63 or fewer ASCII characters
   * @param description
   *   description is an optional free-form text provided by the author of the instrument. The API MUST treat it as an
   *   opaque string
   * @param callback
   *   callback which observes measurements when invoked
   */
  def observableUpDownCounter(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
    observableUpDownCounterLong(name, unit, description)(callback)

  /**
   * Builds an Asynchronous Gauge instrument with the given callback.
   *
   * @param name
   *   the name of the Counter. Instrument names must consist of 255 or fewer characters including alphanumeric, _, .,
   *   -, and start with a letter
   * @param unit
   *   instrument units must be 63 or fewer ASCII characters
   * @param description
   *   description is an optional free-form text provided by the author of the instrument. The API MUST treat it as an
   *   opaque string
   * @param callback
   *   callback which observes measurements when invoked
   */
  def observableGauge(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Double] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
    observableGaugeDouble(name, unit, description)(callback)

  def counterLong(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): Counter[Long]

  def counterDouble(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): Counter[Double]

  def upDownCounterLong(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): UpDownCounter[Long]

  def upDownCounterDouble(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): UpDownCounter[Double]

  def gaugeLong(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): Gauge[Long]

  def gaugeDouble(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(implicit trace: Trace): Gauge[Double]

  def histogramLong(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None,
    boundaries: Option[Chunk[Long]] = None
  )(implicit trace: Trace): Histogram[Long]

  def histogramDouble(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None,
    boundaries: Option[Chunk[Double]] = None
  )(implicit trace: Trace): Histogram[Double]

  def observableCounterLong(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit]

  def observableCounterDouble(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Double] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit]

  def observableUpDownCounterLong(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit]

  def observableUpDownCounterDouble(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Double] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit]

  def observableGaugeLong(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit]

  def observableGaugeDouble(
    name: String,
    unit: Option[String] = None,
    description: Option[String] = None
  )(callback: ObservableMeasurement[Double] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit]

}

private[opentelemetry] object Meter {

  def make(builder: Instrument.Builder): Meter =
    new Meter {

      private val unsafeRuntime = Runtime.default.unsafe

      override def counterLong(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(implicit trace: Trace): Counter[Long] =
        builder.counterLong(name, unit, description)

      override def counterDouble(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(implicit trace: Trace): Counter[Double] =
        builder.counterDouble(name, unit, description)

      override def upDownCounterLong(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(implicit trace: Trace): UpDownCounter[Long] =
        builder.upDownCounterLong(name, unit, description)

      override def upDownCounterDouble(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(implicit trace: Trace): UpDownCounter[Double] =
        builder.upDownCounterDouble(name, unit, description)

      override def histogramLong(
        name: String,
        unit: Option[String],
        description: Option[String],
        boundaries: Option[Chunk[Long]]
      )(implicit trace: Trace): Histogram[Long] =
        builder.histogramLong(name, unit, description, boundaries)

      override def histogramDouble(
        name: String,
        unit: Option[String],
        description: Option[String],
        boundaries: Option[Chunk[Double]]
      )(implicit trace: Trace): Histogram[Double] =
        builder.histogramDouble(name, unit, description, boundaries)

      override def gaugeLong(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(implicit trace: Trace): Gauge[Long] =
        builder.gaugeLong(name, unit, description)

      override def gaugeDouble(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(implicit trace: Trace): Gauge[Double] =
        builder.gaugeDouble(name, unit, description)

      override def observableCounterLong(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
        register[Long](builder.observableCounterLong(name, unit, description)(_))(callback)

      override def observableCounterDouble(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(callback: ObservableMeasurement[Double] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
        register[Double](builder.observableCounterDouble(name, unit, description)(_))(callback)

      override def observableUpDownCounterLong(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
        register[Long](builder.observableUpDownCounterLong(name, unit, description)(_))(callback)

      override def observableUpDownCounterDouble(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(callback: ObservableMeasurement[Double] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
        register[Double](builder.observableUpDownCounterDouble(name, unit, description)(_))(callback)

      override def observableGaugeLong(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(callback: ObservableMeasurement[Long] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
        register[Long](builder.observableGaugeLong(name, unit, description)(_))(callback)

      override def observableGaugeDouble(
        name: String,
        unit: Option[String],
        description: Option[String]
      )(callback: ObservableMeasurement[Double] => Task[Unit])(implicit trace: Trace): RIO[Scope, Unit] =
        register[Double](builder.observableGaugeDouble(name, unit, description)(_))(callback)

      private def register[A](build: (ObservableMeasurement[A] => Unit) => AutoCloseable)(
        callback: ObservableMeasurement[A] => Task[Unit]
      )(implicit trace: Trace): RIO[Scope, Unit] =
        ZIO
          .fromAutoCloseable(
            ZIO.attempt {
              build { measurement =>
                Unsafe.unsafe { implicit unsafe =>
                  unsafeRuntime.run(callback(measurement)).getOrThrowFiberFailure()
                }
              }
            }
          )
          .unit

    }

}
