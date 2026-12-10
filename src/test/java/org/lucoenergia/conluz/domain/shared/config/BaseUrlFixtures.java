package org.lucoenergia.conluz.domain.shared.config;

import java.util.stream.Stream;

/**
 * Base URLs whose verdict the configuration writes give, shared by every test that checks another path gives the
 * same verdict (#414). Each list is what the writes' {@code @NotBlank @URL} actually decides, odd cases included,
 * not what a valid URL ought to be.
 */
public final class BaseUrlFixtures {

    private BaseUrlFixtures() {
    }

    public static Stream<String> rejected() {
        return Stream.of(
                "",
                " ",
                "not-a-url",
                "example.com/thirdData",
                "htp://example.com",
                "https//example.com",
                // An empty authority: Hibernate Validator 9 refuses it, where 8 accepted it as java.net.URL does (#679)
                "http://"
        );
    }

    public static Stream<String> accepted() {
        return Stream.of(
                "https://datadis.es",
                "http://localhost:8000/thirdData",
                "ftp://example.com"
        );
    }
}
