package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;

/**
 * Attaches modules to new or newly active attachments, next to the types' own {@code autoAttach} rules. Data-driven
 * attachment such as prototypes goes through these. Register one with {@link ModuleSystem#addRule}.
 */
public interface AttachRule {

    /**
     * Whether the rule may attach anything to attachments of this type. Platforms skip creating an attachment for a rule
     * that can't apply.
     */
    boolean appliesTo(AttachmentType<?, ?> type);

    /**
     * Attaches what the rule wants. Runs on the attachment's thread, after its saved modules were read, so modules it
     * already has should be left alone.
     */
    void apply(Attachment attachment);
}
