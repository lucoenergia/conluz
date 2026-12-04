package org.lucoenergia.conluz.infrastructure.shared.email.layout;

/**
 * The two bodies of one email, carrying the same information.
 *
 * @param text the plain-text body
 * @param html the HTML body
 */
public record RenderedEmail(String text, String html) {
}
