package xyz.volcanobay.empiric.core.registry.fixtures.annotateddup;

import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.registry.Register;

public final class DuplicateHolder {

    private DuplicateHolder() {
    }

    public static final class DupType extends AttachmentType<TestAttachment, Object> {

        public DupType() {
            super("dup:holder");
        }

        @Override
        public TestAttachment get(Object key) {
            return null;
        }

        @Override
        public void writeKey(DataBuffer buffer, TestAttachment attachment, DataContext context) {
        }

        @Override
        public TestAttachment readKey(DataBuffer buffer, Side side, DataContext context) {
            return null;
        }
    }

    @Register
    public static final DupType HOLDER = new DupType();
}
