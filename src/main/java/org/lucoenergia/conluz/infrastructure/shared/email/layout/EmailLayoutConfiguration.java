package org.lucoenergia.conluz.infrastructure.shared.email.layout;

import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebProperties;
import org.lucoenergia.conluz.infrastructure.shared.web.PublicWebUrl;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Builds the layout every email is rendered with. The logo is loaded from the public web URL, and left out when
 * that URL is missing or invalid.
 */
@Configuration
@EnableConfigurationProperties(PublicWebProperties.class)
public class EmailLayoutConfiguration {

    @Bean
    EmailLayout emailLayout(MessageSource messageSource, PublicWebProperties webProperties) {
        return new EmailLayout(messageSource, PublicWebUrl.of(webProperties.publicUrl()));
    }
}
