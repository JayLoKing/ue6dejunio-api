package bo.edu.univalle.sis.ue6dejunio_api.domain.models.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordPolicyTest {

    private static final Pattern RULE = Pattern.compile(PasswordPolicy.REGEX);

    @ParameterizedTest
    @ValueSource(strings = {"Abcdef1!", "Mine-Own-Pass-9", "Zz9_zzzz", "Pandú#2026"})
    void aPasswordWithEveryRequirementAndNoWhitespace_matches(String password) {
        assertThat(RULE.matcher(password).matches()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Abc def1!", // a space in the middle
                "Abcdefg1 ", // a trailing space
                " Abcdefg1!", // a leading space
                "Abcdefg1\n", // a trailing line break
                "Abcdefg1!\t", // a tab
                "Abcdefg 1", // the space was the only "special" character
                "Abcdefg 1!", // otherwise valid, still has a space
                "Abc def1!", // a non-breaking space, which ASCII-only \s misses
                "Abcdefg 1", // the non-breaking space was the only "special" character
                "Abc def1!", // an em space
                "Abc\tdef1!", // a tab in the middle
            })
    void anyWhitespace_isRejected(String password) {
        assertThat(RULE.matcher(password).matches()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Ab1!xyz", "abcdefg1!", "ABCDEFG1!", "Abcdefgh!", "Abcdefgh1"})
    void aMissingRequirement_isRejected(String password) {
        assertThat(RULE.matcher(password).matches()).isFalse();
    }

    @Test
    void theMessage_mentionsTheNoSpacesRule() {
        assertThat(PasswordPolicy.MESSAGE).contains("sin espacios");
    }
}
