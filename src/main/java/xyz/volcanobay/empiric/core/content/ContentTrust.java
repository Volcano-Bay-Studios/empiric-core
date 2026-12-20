package xyz.volcanobay.empiric.core.content;

/**
 * What a player decided for one server's content, and when the client has to ask again.
 *
 * @param contentHash the {@link ContentManifest#hash()} the player last decided on
 * @param codeHash    the {@link ContentManifest#codeHash()} the player last allowed, or empty
 * @param choice      what the player chose
 * @param always      whether to use that choice without asking when the content changes
 * @param codeAlways  whether to accept changed code without asking
 */
public record ContentTrust(String contentHash, String codeHash, Choice choice, boolean always, boolean codeAlways) {

    public enum Choice {
        /**
         * Download everything.
         */
        TRUST,
        /**
         * Join without the content. Only offered when all of it is optional.
         */
        SKIP
    }

    /**
     * What the client does with a manifest.
     *
     * @param askContent whether to show the sync screen
     * @param askCode    whether to show the code warning
     * @param choice     the remembered choice to use when nothing is asked, else null
     * @param codeChanged whether the code differs from what the player last allowed, so the download screen says it is
     *                   updating code
     */
    public record Plan(boolean askContent, boolean askCode, Choice choice, boolean codeChanged) {
    }

    /**
     * Decides what to do with a manifest given what the player decided before, or null if they never joined.
     */
    public static Plan plan(ContentManifest manifest, ContentTrust trust) {
        boolean hasCode = manifest.hasCode();
        boolean codeChanged = hasCode && (trust == null || !manifest.codeHash().equals(trust.codeHash()));
        if (trust == null) {
            return new Plan(true, hasCode, null, codeChanged);
        }
        boolean same = manifest.hash().equals(trust.contentHash());
        boolean skipAllowed = trust.choice() != Choice.SKIP || manifest.allOptional();
        boolean askContent = !(same || trust.always()) || !skipAllowed;
        boolean askCode = codeChanged && !trust.codeAlways();
        Choice choice = askContent ? null : trust.choice();
        return new Plan(askContent, askCode, choice, codeChanged);
    }

    /**
     * What to remember after the player decided.
     */
    public static ContentTrust decided(ContentManifest manifest, Choice choice, boolean always, boolean codeAlways) {
        return new ContentTrust(manifest.hash(), choice == Choice.TRUST ? manifest.codeHash() : "", choice, always, codeAlways);
    }
}
