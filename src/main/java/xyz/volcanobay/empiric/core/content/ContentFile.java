package xyz.volcanobay.empiric.core.content;

/**
 * One file of a content source as the manifest lists it.
 *
 * @param path     its path inside the package, such as {@code data/mod/prototypes/foo.json}
 * @param pack     the id of the package it comes from
 * @param hash     its SHA-256, which is also its name in the client's cache
 * @param optional whether a player may join without it
 */
public record ContentFile(String path, String pack, String hash, long size, ContentCategory category, boolean optional) {
}
