package oneechan.host.net

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

class CloudflareDetectorTest {
    @ParameterizedTest(name = "cf-mitigated={0} -> {1}")
    @CsvSource(
        nullValues = ["null"],
        value = [
            "challenge, true",
            "Challenge, true",
            "other, false",
            "null, false",
        ],
    )
    fun `only the header marks a challenge`(
        cfMitigated: String?,
        expected: Boolean,
    ) {
        assertEquals(expected, CloudflareDetector.isChallenge(cfMitigated))
    }
}
