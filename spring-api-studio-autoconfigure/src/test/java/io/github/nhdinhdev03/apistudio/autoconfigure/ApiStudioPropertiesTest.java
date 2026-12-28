package io.github.nhdinhdev03.apistudio.autoconfigure;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApiStudioPropertiesTest {

    @Test
    void normalizesStudioPathSafely() {
        ApiStudioProperties props = new ApiStudioProperties();
        assertThat(props.normalizedPath()).isEqualTo("/api-studio");

        props.setPath(null);
        assertThat(props.normalizedPath()).isEqualTo("/api-studio");
        props.setPath("   ");
        assertThat(props.normalizedPath()).isEqualTo("/api-studio");
        props.setPath("/");
        assertThat(props.normalizedPath()).isEqualTo("/api-studio");
        props.setPath("///");
        assertThat(props.normalizedPath()).isEqualTo("/api-studio");
        props.setPath("dev/studio///");
        assertThat(props.normalizedPath()).isEqualTo("/dev/studio");
        props.setPath(" /custom-ui/ ");
        assertThat(props.normalizedPath()).isEqualTo("/custom-ui");
    }

    @Test
    void normalizesOpenApiPath() {
        ApiStudioProperties props = new ApiStudioProperties();
        props.setOpenApiPath("");
        assertThat(props.normalizedOpenApiPath()).isEqualTo("/v3/api-docs");
        props.setOpenApiPath("openapi/docs");
        assertThat(props.normalizedOpenApiPath()).isEqualTo("/openapi/docs");
    }

    @Test
    void detectsBlockedProfilesIncludingTokenizedVariants() {
        List<String> defaults = List.of("prod", "production", "prd");
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"prod"}, defaults)).isTrue();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"production"}, defaults)).isTrue();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"prd"}, defaults)).isTrue();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"prod-us"}, defaults)).isTrue();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"production-k8s"}, defaults)).isTrue();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"prd_eu"}, defaults)).isTrue();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"api.PROD"}, defaults)).isTrue();

        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"dev"}, defaults)).isFalse();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"staging", "local"}, defaults)).isFalse();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{}, defaults)).isFalse();
        assertThat(ApiStudioProperties.isBlockedProfile(null, defaults)).isFalse();
        assertThat(ApiStudioProperties.isBlockedProfile(new String[]{"prod"}, List.of())).isFalse();
    }

    @Test
    void clampsNumericSettingsAndGuardsNullCollections() {
        ApiStudioProperties props = new ApiStudioProperties();
        props.setMaxResponseBufferBytes(-100);
        assertThat(props.getMaxResponseBufferBytes()).isZero();
        props.setBlockedProfiles(null);
        assertThat(props.getBlockedProfiles()).isEmpty();
        props.setExcludePaths(null);
        assertThat(props.getExcludePaths()).isEmpty();
        props.setScenarios(null);
        assertThat(props.getScenarios()).isEmpty();
        props.setSqlProfiler(null);
        assertThat(props.getSqlProfiler()).isNotNull();

        ApiStudioProperties.SqlProfiler sql = props.getSqlProfiler();
        sql.setNPlusOneThreshold(1);
        sql.setDuplicateQueryThreshold(0);
        sql.setLargeResultThreshold(0);
        sql.setSlowQueryMs(0);
        sql.setMaxTraces(2);
        sql.setMaxQueriesPerRequest(3);
        sql.setBasePackages(null);
        sql.setExplain(null);

        assertThat(sql.getNPlusOneThreshold()).isEqualTo(2);
        assertThat(sql.getDuplicateQueryThreshold()).isEqualTo(2);
        assertThat(sql.getLargeResultThreshold()).isEqualTo(1);
        assertThat(sql.getSlowQueryMs()).isEqualTo(1L);
        assertThat(sql.getMaxTraces()).isEqualTo(10);
        assertThat(sql.getMaxQueriesPerRequest()).isEqualTo(10);
        assertThat(sql.getBasePackages()).isEmpty();
        assertThat(sql.getExplain()).isNotNull();

        sql.getExplain().setTimeoutSeconds(0);
        assertThat(sql.getExplain().getTimeoutSeconds()).isEqualTo(1);
    }
}
