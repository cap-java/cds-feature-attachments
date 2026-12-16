/*
 * © 2024-2025 SAP SE or an SAP affiliate company and cds-feature-attachments contributors.
 */
package com.sap.cds.feature.attachments.handler.applicationservice.modifyevents;

import com.sap.cds.CdsData;
import com.sap.cds.feature.attachments.generated.cds4j.sap.attachments.Attachments;
import com.sap.cds.feature.attachments.handler.applicationservice.readhelper.AttachmentErrorStatuses;
import com.sap.cds.feature.attachments.service.AttachmentService;
import com.sap.cds.services.utils.ErrorStatusException;
import java.io.InputStream;
import java.util.Objects;
import java.util.Optional;

/**
 * The class {@link ModifyAttachmentEventFactory} is a factory class that creates the corresponding
 * event for the attachment service {@link AttachmentService}. The class is used to determine the
 * event that should be executed based on the content, the contentId and the existingData.<br>
 * The events could be:
 *
 * <ul>
 *   <li>create
 *   <li>update
 *   <li>deleteContent
 *   <li>doNothing
 * </ul>
 */
public class ModifyAttachmentEventFactory {

  private final CreateAttachmentEvent createEvent;
  private final UpdateAttachmentEvent updateEvent;
  private final MarkAsDeletedAttachmentEvent deleteEvent;
  private final DoNothingAttachmentEvent doNothingEvent;
  private final boolean scanEnabledButMissing;

  public ModifyAttachmentEventFactory(
      CreateAttachmentEvent createEvent,
      UpdateAttachmentEvent updateEvent,
      MarkAsDeletedAttachmentEvent deleteEvent,
      DoNothingAttachmentEvent doNothingEvent,
      boolean scanEnabledButMissing) {
    this.createEvent = createEvent;
    this.updateEvent = updateEvent;
    this.deleteEvent = deleteEvent;
    this.doNothingEvent = doNothingEvent;
    this.scanEnabledButMissing = scanEnabledButMissing;
  }

  /**
   * Returns the event that should be executed based on the given parameters.
   *
   * @param content the optional content as {@link InputStream}
   * @param contentId the optional content id
   * @param attachment the existing {@link CdsData data}
   * @return the corresponding {@link ModifyAttachmentEvent} that should be executed
   */
  public ModifyAttachmentEvent getEvent(
      InputStream content, String contentId, Attachments attachment) {
    if (content != null && scanEnabledButMissing) {
      throw new ErrorStatusException(AttachmentErrorStatuses.NO_SCANNER);
    }
    Optional<ModifyAttachmentEvent> event =
        contentId != null
            ? handleExistingContentId(content, contentId, attachment.getContentId())
            : handleNonExistingContentId(content, attachment.getContentId());
    return event.orElse(doNothingEvent);
  }

  private Optional<ModifyAttachmentEvent> handleExistingContentId(
      InputStream content, String contentId, String existingContentId) {
    ModifyAttachmentEvent event = null;
    if (Objects.nonNull(existingContentId) && !contentId.equals(existingContentId)) {
      event = Objects.nonNull(content) ? updateEvent : deleteEvent;
    }
    return Optional.ofNullable(event);
  }

  private Optional<ModifyAttachmentEvent> handleNonExistingContentId(
      Object content, Object existingContentId) {
    ModifyAttachmentEvent event = null;
    if (Objects.nonNull(existingContentId)) {
      if (Objects.nonNull(content)) {
        event = updateEvent;
      } else {
        event = deleteEvent;
      }
    } else {
      if (Objects.nonNull(content)) {
        event = createEvent;
      }
    }
    return Optional.ofNullable(event);
  }
}
