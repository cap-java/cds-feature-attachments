/*
 * © 2024-2025 SAP SE or an SAP affiliate company and cds-feature-attachments contributors.
 */
package com.sap.cds.feature.attachments.handler.applicationservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.sap.cds.CdsData;
import com.sap.cds.feature.attachments.generated.cds4j.sap.attachments.StatusCode;
import com.sap.cds.feature.attachments.generated.test.cds4j.sap.attachments.Attachments;
import com.sap.cds.feature.attachments.generated.test.cds4j.unit.test.EventItems;
import com.sap.cds.feature.attachments.generated.test.cds4j.unit.test.EventItems_;
import com.sap.cds.feature.attachments.generated.test.cds4j.unit.test.testservice.Attachment_;
import com.sap.cds.feature.attachments.generated.test.cds4j.unit.test.testservice.InlineOnly_;
import com.sap.cds.feature.attachments.generated.test.cds4j.unit.test.testservice.Items;
import com.sap.cds.feature.attachments.generated.test.cds4j.unit.test.testservice.RootTable;
import com.sap.cds.feature.attachments.generated.test.cds4j.unit.test.testservice.RootTable_;
import com.sap.cds.feature.attachments.handler.applicationservice.readhelper.AttachmentStatusException;
import com.sap.cds.feature.attachments.handler.applicationservice.readhelper.LazyProxyInputStream;
import com.sap.cds.feature.attachments.handler.common.AssociationCascader;
import com.sap.cds.feature.attachments.handler.common.FieldAccessor;
import com.sap.cds.feature.attachments.handler.helper.RuntimeHelper;
import com.sap.cds.feature.attachments.service.AttachmentService;
import com.sap.cds.feature.attachments.service.malware.AsyncMalwareScanExecutor;
import com.sap.cds.ql.Select;
import com.sap.cds.ql.cqn.CqnSelect;
import com.sap.cds.services.cds.CdsReadEventContext;
import com.sap.cds.services.persistence.PersistenceService;
import com.sap.cds.services.runtime.CdsRuntime;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ReadAttachmentsHandlerTest {

  private static CdsRuntime runtime;

  private ReadAttachmentsHandler cut;

  private AttachmentService attachmentService;
  private CdsReadEventContext readEventContext;
  private AsyncMalwareScanExecutor asyncMalwareScanExecutor;
  private PersistenceService persistenceService;

  @BeforeAll
  static void classSetup() {
    runtime = RuntimeHelper.runtime;
  }

  @BeforeEach
  void setup() {
    attachmentService = mock(AttachmentService.class);
    asyncMalwareScanExecutor = mock(AsyncMalwareScanExecutor.class);
    persistenceService = mock(PersistenceService.class);
    cut =
        new ReadAttachmentsHandler(
            attachmentService,
            asyncMalwareScanExecutor,
            persistenceService,
            new AssociationCascader());
    cut.setScanEnabled(true);

    readEventContext = mock(CdsReadEventContext.class);
  }

  @DisplayName("processBefore does not throw for entity with attachment associations")
  @Test
  void fieldNamesCorrectReadWithAssociations() {
    var select = Select.from(RootTable_.class).columns(RootTable_::ID);
    mockEventContext(RootTable_.CDS_NAME, select);

    assertThatCode(() -> cut.processBefore(readEventContext)).doesNotThrowAnyException();
  }

  @DisplayName("processBefore does not throw for entity without attachment associations")
  @Test
  void fieldNamesCorrectReadWithoutAssociations() {
    var select = Select.from(Attachment_.class).columns(Attachment_::ID);
    mockEventContext(Attachment_.CDS_NAME, select);

    assertThatCode(() -> cut.processBefore(readEventContext)).doesNotThrowAnyException();
  }

  @DisplayName("processBefore does not throw for entity without media fields")
  @Test
  void noFieldNamesFound() {
    var select = Select.from(EventItems_.class).columns(EventItems_::note);
    mockEventContext(EventItems_.CDS_NAME, select);

    assertThatCode(() -> cut.processBefore(readEventContext)).doesNotThrowAnyException();
  }

  @DisplayName("content fields in deeply nested structures are wrapped in a lazy proxy")
  @Test
  void dataFilledWithDeepStructure() throws IOException {
    var testString = "test";
    try (var testStream = new ByteArrayInputStream(testString.getBytes(StandardCharsets.UTF_8))) {

      var item1 = Items.create();
      var attachmentWithNullValueContent = createAttachment();
      attachmentWithNullValueContent.setContent(null);
      item1.setId("item id1");
      item1.setAttachments(List.of(attachmentWithNullValueContent));

      var item2 = Items.create();
      var attachmentWithoutContentField = createAttachment();
      attachmentWithoutContentField.remove(Attachments.CONTENT);
      item2.setId("item id2");
      item2.setAttachments(List.of(attachmentWithoutContentField));

      var item3 = Items.create();
      item3.setId("item id3");

      var item4 = Items.create();
      var attachmentWithStreamAsContent = createAttachment();
      attachmentWithStreamAsContent.setContent(testStream);
      item4.setId("item id4");
      item4.setAttachments(List.of(attachmentWithStreamAsContent));

      var item5 = Items.create();
      var attachmentWithStreamContentButWithoutContentId = createAttachment();
      var inputMock = mock(InputStream.class);
      attachmentWithStreamContentButWithoutContentId.setContent(inputMock);
      attachmentWithStreamContentButWithoutContentId.remove(Attachments.CONTENT_ID);
      item5.setId("item id5");
      item5.setAttachments(List.of(attachmentWithStreamContentButWithoutContentId));
      var root1 = RootTable.create();
      root1.setItemTable(List.of(item2, item1, item4, item5));
      var root2 = RootTable.create();
      root2.setItemTable(List.of(item3));

      var select = Select.from(RootTable_.class);
      mockEventContext(RootTable_.CDS_NAME, select);

      cut.processAfter(readEventContext, List.of(root1, root2));

      assertThat(attachmentWithNullValueContent.getContent())
          .isInstanceOf(LazyProxyInputStream.class);
      assertThat(attachmentWithoutContentField.getContent()).isNull();
      assertThat(attachmentWithStreamAsContent.getContent())
          .isInstanceOf(LazyProxyInputStream.class);
      assertThat(attachmentWithStreamContentButWithoutContentId.getContent()).isEqualTo(inputMock);
      verifyNoInteractions(attachmentService);
    }
  }

  @DisplayName("attachment content is lazily loaded from attachment service on first read")
  @Test
  void setAttachmentServiceCalled() throws IOException {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));

    var testString = "test";
    try (var testStream = new ByteArrayInputStream(testString.getBytes(StandardCharsets.UTF_8))) {
      when(attachmentService.readAttachment(any())).thenReturn(testStream);
      var attachment = createAttachment();
      attachment.setContent(null);

      cut.processAfter(readEventContext, List.of(attachment));

      assertThat(attachment.getContent()).isInstanceOf(LazyProxyInputStream.class);
      verifyNoInteractions(attachmentService);
      byte[] bytes = attachment.getContent().readAllBytes();
      assertThat(bytes).isEqualTo(testString.getBytes(StandardCharsets.UTF_8));
      verify(attachmentService).readAttachment(attachment.getContentId());
    }
  }

  @DisplayName("download is rejected for non-clean status: {0}")
  @ParameterizedTest
  @ValueSource(strings = {StatusCode.INFECTED, StatusCode.UNSCANNED})
  @EmptySource
  @NullSource
  void wrongStatusThrowsException(String status) {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setContent(null);
    attachment.setStatus(status);

    List<CdsData> attachments = List.of(attachment);
    assertThatThrownBy(() -> cut.processAfter(readEventContext, attachments))
        .isInstanceOf(AttachmentStatusException.class);
  }

  @DisplayName("unscanned attachment with content triggers scan and rejects download")
  @Test
  void scannerCalledForUnscannedAttachments() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setStatus(StatusCode.UNSCANNED);

    assertThatThrownBy(() ->
            cut.processAfter(readEventContext, List.of(attachment))).isInstanceOf(AttachmentStatusException.class);

    verify(asyncMalwareScanExecutor)
        .scanAsync(
            readEventContext.getTarget(),
            attachment.getContentId(),
            new FieldAccessor.Composition());
  }

  @DisplayName("unscanned attachments are scanned if no content is provided")
  @Test
  void scannerCalledForUnscannedAttachmentsIfNoContentProvided() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setContent(null);
    attachment.setStatus(StatusCode.UNSCANNED);

    assertThatThrownBy(() -> cut.processAfter(readEventContext, List.of(attachment)))
        .isInstanceOf(AttachmentStatusException.class);

    verify(asyncMalwareScanExecutor)
        .scanAsync(
            readEventContext.getTarget(),
            attachment.getContentId(),
            new FieldAccessor.Composition());
  }

  @DisplayName("infected attachment does not trigger scan")
  @Test
  void scannerNotCalledForInfectedAttachments() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setContent(null);
    attachment.setStatus(StatusCode.INFECTED);

    assertThatThrownBy(() ->
    cut.processAfter(readEventContext, List.of(attachment))).isInstanceOf(AttachmentStatusException.class);

    verifyNoInteractions(asyncMalwareScanExecutor);
  }

  @DisplayName("stale clean attachment triggers rescan, status transitions to SCANNING, and download is rejected")
  @Test
  void scannerCalledForStaleCleanAttachment() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setScannedAt(Instant.now().minus(4, ChronoUnit.DAYS));

    List<CdsData> attachments = List.of(attachment);
    assertThatThrownBy(() -> cut.processAfter(readEventContext, attachments))
        .isInstanceOf(AttachmentStatusException.class);

    verify(persistenceService).run(any(com.sap.cds.ql.cqn.CqnUpdate.class));
    verify(asyncMalwareScanExecutor)
        .scanAsync(
            readEventContext.getTarget(),
            attachment.getContentId(),
            new FieldAccessor.Composition());
    assertThat(attachment.getStatus()).isEqualTo(StatusCode.SCANNING);
  }

  @DisplayName("attachments without timestamps are scanned")
  @Test
  void scannerCalledForCleanAttachmentWithNullScannedAt() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setScannedAt(null);

    List<CdsData> attachments = List.of(attachment);
    assertThatThrownBy(() -> cut.processAfter(readEventContext, attachments))
        .isInstanceOf(AttachmentStatusException.class);

    verify(persistenceService).run(any(com.sap.cds.ql.cqn.CqnUpdate.class));
    verify(asyncMalwareScanExecutor)
        .scanAsync(
            readEventContext.getTarget(),
            attachment.getContentId(),
            new FieldAccessor.Composition());
    assertThat(attachment.getStatus()).isEqualTo(StatusCode.SCANNING);
  }

  @DisplayName("recently scanned clean attachment is served without triggering a rescan")
  @Test
  void scannerNotCalledForFreshCleanAttachment() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setScannedAt(Instant.now().minus(1, ChronoUnit.DAYS));

    cut.processAfter(readEventContext, List.of(attachment));

    verifyNoInteractions(asyncMalwareScanExecutor);
    verifyNoInteractions(persistenceService);
    assertThat(attachment.getStatus()).isEqualTo(StatusCode.CLEAN);
  }

  @DisplayName("clean attachment scanned within threshold is not rescanned")
  @Test
  void scannerNotCalledForCleanAttachmentScannedExactlyAtThreshold() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setScannedAt(
        Instant.now().minus(ReadAttachmentsHandler.RESCAN_THRESHOLD).plusSeconds(60));

    cut.processAfter(readEventContext, List.of(attachment));

    verifyNoInteractions(asyncMalwareScanExecutor);
    verifyNoInteractions(persistenceService);
  }

  @DisplayName("read is rejected for unscanned attachments")
  @Test
  void rejectUnscanned() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setStatus(StatusCode.UNSCANNED);

    assertThatThrownBy(() -> cut.processAfter(readEventContext, List.of(attachment)))
        .isInstanceOf(AttachmentStatusException.class);

    verify(asyncMalwareScanExecutor)
        .scanAsync(
            readEventContext.getTarget(),
            attachment.getContentId(),
            new FieldAccessor.Composition());
    verifyNoInteractions(persistenceService);
  }

  @DisplayName("entities without media fields are not processed")
  @Test
  void attachmentServiceNotCalledIfNoMediaType() {
    var eventItem = EventItems.create();
    eventItem.setId1("test");
    mockEventContext(EventItems_.CDS_NAME, mock(CqnSelect.class));

    cut.processAfter(readEventContext, List.of(eventItem));

    verifyNoInteractions(attachmentService);
  }

  @DisplayName("status is not validated when reading metadata (non-$value request)")
  @Test
  void statusNotVerifiedIfNotOnlyContentIsRequested() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = createAttachment();
    attachment.setStatus(StatusCode.INFECTED);
    attachment.setId(UUID.randomUUID().toString());

    cut.processAfter(readEventContext, List.of(attachment));
  }

  @DisplayName("attachment without contentId leaves content null")
  @Test
  void emptyContentIdAndEmptyContentReturnNullContent() {
    mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
    var attachment = Attachments.create();
    attachment.setStatus(StatusCode.INFECTED);
    attachment.setContent(null);

    cut.processAfter(readEventContext, List.of(attachment));

    assertThat(attachment.getContent()).isNull();
  }

  @DisplayName("If scanning is disabled, ")
  @Nested
  class ScanningDisabled {

    private Attachments attachment;

    @BeforeEach
    void setup() {
      cut.setScanEnabled(false);

      mockEventContext(Attachment_.CDS_NAME, mock(CqnSelect.class));
      attachment = createAttachment();
    }

    @DisplayName("stale clean attachments are not rescanned")
    @Test
    void noRescanClean() {
      attachment.setStatus(StatusCode.CLEAN);
      attachment.setScannedAt(Instant.now().minus(4, ChronoUnit.DAYS));

      cut.processAfter(readEventContext, List.of(attachment));

      verifyNoInteractions(asyncMalwareScanExecutor);
      verifyNoInteractions(persistenceService);
      assertThat(attachment.getStatus()).isEqualTo(StatusCode.CLEAN);
    }

    @DisplayName("clean attachment without timestamps are not rescanned")
    @Test
    void noRescanWithoutTimestamp() {
      attachment.setContent(mock(InputStream.class));
      attachment.setStatus(StatusCode.CLEAN);
      attachment.setScannedAt(null);

      cut.processAfter(readEventContext, List.of(attachment));

      verifyNoInteractions(asyncMalwareScanExecutor);
      verifyNoInteractions(persistenceService);
      assertThat(attachment.getStatus()).isEqualTo(StatusCode.CLEAN);
    }

    @DisplayName("unscanned attachments can be downloaded")
    @Test
    void canDownloadUnscanned() {
      attachment.setContent(mock(InputStream.class));
      attachment.setStatus(StatusCode.UNSCANNED);

      List<CdsData> attachments = List.of(attachment);
      assertThatCode(() -> cut.processAfter(readEventContext, attachments)).doesNotThrowAnyException();

      verifyNoInteractions(asyncMalwareScanExecutor);
      verifyNoInteractions(persistenceService);
    }
  }

  @DisplayName("processBefore rewrites CQN for entity with inline attachment fields")
  @Test
  void processBeforeWithInlineOnlyEntity() {
    var select = Select.from(InlineOnly_.class).columns(InlineOnly_::ID);
    mockEventContext(InlineOnly_.CDS_NAME, select);

    cut.processBefore(readEventContext);

    verify(readEventContext).setCqn(any(CqnSelect.class));
  }

  @DisplayName("processBefore rewrites CQN for entity with both composition and inline attachment fields")
  @Test
  void processBeforeWithBothCompositionAndInlineEntity() {
    var select = Select.from(RootTable_.class).columns(RootTable_::ID);
    mockEventContext(RootTable_.CDS_NAME, select);

    cut.processBefore(readEventContext);

    verify(readEventContext).setCqn(any(CqnSelect.class));
  }

  @DisplayName("inline attachment content is wrapped in a lazy proxy")
  @Test
  void processAfterWithInlineAttachmentData() {
    mockEventContext(RootTable_.CDS_NAME, mock(CqnSelect.class));
    var root = RootTable.create();
    root.setProfilePictureContentId("inline-cid");
    root.setProfilePictureContent(mock(InputStream.class));
    root.setProfilePictureStatus(StatusCode.CLEAN);
    root.setProfilePictureScannedAt(Instant.now());

    cut.processAfter(readEventContext, List.of(root));

    assertThat(root.getProfilePictureContent()).isInstanceOf(LazyProxyInputStream.class);
  }

  @DisplayName("inline attachment without contentId returns original content unchanged")
  @Test
  void processAfterWithInlineAttachmentWithoutContentIdReturnsOriginalValue() {
    mockEventContext(RootTable_.CDS_NAME, mock(CqnSelect.class));
    var root = RootTable.create();
    var originalStream = mock(InputStream.class);
    root.setProfilePictureContent(originalStream);

    cut.processAfter(readEventContext, List.of(root));

    assertThat(root.getProfilePictureContent()).isSameAs(originalStream);
  }

  private static Attachments createAttachment() {
    var attachment = Attachments.create();
    attachment.setContentId("some ID");
    attachment.setStatus(StatusCode.CLEAN);
    attachment.setScannedAt(Instant.now());
    attachment.setContent(mock(InputStream.class));
    return attachment;
  }

  private void mockEventContext(String entityName, CqnSelect select) {
    var serviceEntity = runtime.getCdsModel().findEntity(entityName);
    when(readEventContext.getTarget()).thenReturn(serviceEntity.orElseThrow());
    when(readEventContext.getModel()).thenReturn(runtime.getCdsModel());
    when(readEventContext.getCqn()).thenReturn(select);
  }
}
