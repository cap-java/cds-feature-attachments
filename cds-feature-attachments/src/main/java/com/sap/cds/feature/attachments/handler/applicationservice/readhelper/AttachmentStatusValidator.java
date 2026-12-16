/*
 * © 2024-2025 SAP SE or an SAP affiliate company and cds-feature-attachments contributors.
 */
package com.sap.cds.feature.attachments.handler.applicationservice.readhelper;

import com.sap.cds.feature.attachments.generated.cds4j.sap.attachments.StatusCode;

/**
 * The class {@link AttachmentStatusValidator} is responsible for validating the status of an
 * attachment. It checks if the attachment status is CLEAN, and throws an exception if it is not.
 */
public class AttachmentStatusValidator {

  private final boolean scanEnabled;

  public AttachmentStatusValidator(boolean scanEnabled) {
    this.scanEnabled = scanEnabled;
  }

  /**
   * Verifies the status of an attachment. If scanning is disabled via config, the check is skipped
   * and all attachments can be downloaded regardless of their status.
   *
   * @param attachmentStatus the status of the attachment to verify
   * @throws AttachmentStatusException if scanning is active and the attachment status is not CLEAN
   */
  public void rejectIfNotClean(String attachmentStatus) throws AttachmentStatusException {
    if (!scanEnabled) {
      return;
    }
    if (!StatusCode.CLEAN.equals(attachmentStatus)) {
      throw StatusCode.UNSCANNED.equals(attachmentStatus)
              || StatusCode.SCANNING.equals(attachmentStatus)
          ? AttachmentStatusException.getNotScannedException()
          : AttachmentStatusException.getNotCleanException();
    }
  }
}
