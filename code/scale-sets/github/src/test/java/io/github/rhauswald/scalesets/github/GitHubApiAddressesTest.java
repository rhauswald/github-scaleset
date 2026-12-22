package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.PlaceOfTheRunners;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows config_test.go and TestNewGitHubAPIRequest of client_test.go.
class GitHubApiAddressesTest {

    private static GitHubApiAddresses at(String address, boolean forceGhes) {
        return new GitHubApiAddresses(PlaceOfTheRunners.at(address), forceGhes);
    }

    @Test
    void theApiOfHostedGitHubIsOnItsApiHost() {
        Map<String, String> expected = Map.of(
                "https://github.com/org/repo", "https://api.github.com/app/installations/123/access_tokens",
                "https://www.github.com/org/repo", "https://api.github.com/app/installations/123/access_tokens",
                "http://github.localhost/org/repo", "http://api.github.localhost/app/installations/123/access_tokens",
                "https://github.ghe.com/org/repo", "https://api.github.ghe.com/app/installations/123/access_tokens");

        expected.forEach((address, api) -> {
            assertTrue(at(address, false).isHosted(), address);
            assertEquals(api, at(address, false).of("/app/installations/123/access_tokens").toString(), address);
        });
    }

    @Test
    void theApiOfGitHubEnterpriseServerIsUnderApiV3() {
        Map<String, String> expected = Map.of(
                "https://my-instance.com/org/repo", "https://my-instance.com/api/v3/some/path",
                "http://localhost/org/repo", "http://localhost/api/v3/some/path",
                "https://ghes.example:8443/org", "https://ghes.example:8443/api/v3/some/path",
                "https://github.com:443/org", "https://github.com:443/api/v3/some/path");

        expected.forEach((address, api) -> {
            assertFalse(at(address, false).isHosted(), address);
            assertEquals(api, at(address, false).of("/some/path").toString(), address);
        });
    }

    @Test
    void forcingGhesMakesEvenGheComAnEnterpriseServer() {
        GitHubApiAddresses addresses = at("https://test.ghe.com/org/repo", true);

        assertFalse(addresses.isHosted());
        assertEquals("https://test.ghe.com/api/v3/some/path", addresses.of("/some/path").toString());
    }

    @Test
    void theRegistrationTokenIsMadeForTheScopeOfThePlace() {
        assertEquals("/orgs/my-org/actions/runners/registration-token",
                at("https://github.com/my-org", false).registrationTokenPath());
        assertEquals("/repos/my-org/my-repo/actions/runners/registration-token",
                at("https://github.com/my-org/my-repo/", false).registrationTokenPath());
        assertEquals("/enterprises/my-enterprise/actions/runners/registration-token",
                at("https://github.com/Enterprises/my-enterprise", false).registrationTokenPath());
    }

    @Test
    void anAddressThatIsNoPlaceIsRefused() {
        for (String address : new String[] {"https://github.com/", "https://github.com",
                "https://github.com/some/random/path"}) {
            assertThrows(IllegalArgumentException.class, () -> PlaceOfTheRunners.at(address), address);
        }
    }
}
