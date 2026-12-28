package io.github.nhdinhdev03.apistudio.profiler;

import com.example.originapp.OriginTestCaller;
import com.fasterxml.jackson.databind.ser.StudioOsivTestSerializer;
import com.other.originwrapper.OuterPreferredCaller;
import org.hibernate.proxy.StudioOsivTestProxy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SqlOriginResolverTest {

    @Test
    void extractsAppFrameFiltersFrameworkFramesAndPrefersBasePackages() {
        SqlOriginResolver resolver = new SqlOriginResolver(List.of("com.other.originwrapper"));
        SqlOriginResolver.OriginInfo info = OuterPreferredCaller.invokeThroughInner(resolver);

        assertThat(info.origin()).startsWith("OuterPreferredCaller.java:");
        assertThat(info.stackFrames()).isNotEmpty();
        assertThat(info.stackFrames().get(0)).contains("com.other.originwrapper.OuterPreferredCaller#invokeThroughInner");
        assertThat(info.stackFrames()).noneMatch(f -> f.startsWith("io.github.nhdinhdev03.apistudio."));
        assertThat(info.stackFrames()).noneMatch(f -> f.startsWith("org.junit."));
        assertThat(info.osivTriggered()).isFalse();
    }

    @Test
    void detectsOsivOnlyWhenHibernateLazyInitPrecedesSerializationFrame() {
        SqlOriginResolver resolver = new SqlOriginResolver(List.of("com.example.originapp"));

        SqlOriginResolver.OriginInfo osiv = StudioOsivTestSerializer.simulateSerialize(
                () -> StudioOsivTestProxy.simulateLazyInit(() -> OriginTestCaller.invoke(resolver))
        );
        assertThat(osiv.osivTriggered()).isTrue();
        assertThat(osiv.origin()).startsWith("OriginTestCaller.java:");

        // Lazy init without serializer/view frame should NOT be flagged OSIV.
        SqlOriginResolver.OriginInfo lazyOnly = StudioOsivTestProxy.simulateLazyInit(() -> OriginTestCaller.invoke(resolver));
        assertThat(lazyOnly.osivTriggered()).isFalse();

        // Serializer frame without lazy init should NOT be flagged OSIV.
        SqlOriginResolver.OriginInfo serOnly = StudioOsivTestSerializer.simulateSerialize(() -> OriginTestCaller.invoke(resolver));
        assertThat(serOnly.osivTriggered()).isFalse();
    }

    @Test
    void retainsNonInternalSubpackagesAndFiltersCatalinaFrames() {
        SqlOriginResolver resolver = new SqlOriginResolver(List.of("io.github.nhdinhdev03.apistudio.demo"));
        SqlOriginResolver.OriginInfo info = org.apache.catalina.core.StudioCatalinaTestFilterChain.invoke(
                () -> io.github.nhdinhdev03.apistudio.demo.DemoOriginTestCaller.invoke(resolver)
        );

        assertThat(info.origin()).startsWith("DemoOriginTestCaller.java:");
        assertThat(info.stackFrames()).anyMatch(f -> f.contains("io.github.nhdinhdev03.apistudio.demo.DemoOriginTestCaller#invoke"));
        assertThat(info.stackFrames()).noneMatch(f -> f.startsWith("org.apache.catalina."));
        assertThat(info.stackFrames()).noneMatch(f -> f.startsWith("io.github.nhdinhdev03.apistudio.profiler."));
    }
}
