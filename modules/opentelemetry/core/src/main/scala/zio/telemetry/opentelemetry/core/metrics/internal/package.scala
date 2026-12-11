package zio.telemetry.opentelemetry.core.metrics

import io.opentelemetry.api
import zio._
import zio.metrics.{MetricKey, MetricKeyType, MetricLabel}
import zio.telemetry.opentelemetry.core.common.{Attribute, Attributes}

package object internal {

  private[metrics] def attributes(tags: Set[MetricLabel]): api.common.Attributes =
    if (tags.isEmpty) {
      Attributes.empty
    } else {
      Attributes.fromList(tags.map(t => Attribute.string(t.key, t.value)).toList)
    }

  private[metrics] def frequencyAttributes(key: MetricKey.Frequency, bucket: String): api.common.Attributes =
    attributes(key.tags + MetricLabel("bucket", bucket))

  /**
   * A frequency is exported as the counter of the same name and tags.
   */
  private[metrics] def frequencyCounterKey(key: MetricKey.Frequency): MetricKey.Counter =
    key.copy[MetricKeyType.Counter](key.name, MetricKeyType.Counter, key.tags)

  private[metrics] def logAnnotatedAttributes(attributes: api.common.Attributes, logAnnotated: Boolean)(implicit
    trace: Trace
  ): UIO[api.common.Attributes] =
    if (logAnnotated)
      for {
        annotations <- ZIO.logAnnotations
        annotated    = Attributes.fromList(annotations.map { case (k, v) => Attribute.string(k, v) }.toList)
        builder      = api.common.Attributes.builder()
        _            = builder.putAll(annotated)
        _            = builder.putAll(attributes)
      } yield builder.build()
    else
      ZIO.succeed(attributes)

}
