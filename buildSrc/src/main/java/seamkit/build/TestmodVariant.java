package seamkit.build;

import java.io.File;
import java.util.List;
import java.util.Locale;
import org.gradle.api.GradleException;
import org.gradle.api.Project;

/**
 * The test mod's build-time variant (Task 18, R253): {@code -Ptestmod.variant=<default|alt>}, absent meaning
 * {@code default}. Exactly one variant source tree, {@code common/src/testmodDefault/java} or
 * {@code common/src/testmodAlt/java}, is compiled into the test mod; it holds the one class {@code TestModVariant}.
 * The alt variant registers one more payload ({@code seamkit_testmod:extra}), so its channel version differs: CI's
 * network compatibility case {@code mismatch} runs a server with it. Its test-mod jars carry the classifier
 * {@code alt}, and the loaders refuse every GameTest run with it. The IDE and every build without the property use
 * {@code default}.
 */
public final class TestmodVariant {
    /** The Gradle property that chooses the variant. */
    public static final String PROPERTY = "testmod.variant";
    /** The variant used when the property is absent. */
    public static final String DEFAULT = "default";
    /** Every allowed variant, the default first. */
    public static final List<String> ALLOWED = List.of(DEFAULT, "alt");

    private TestmodVariant() {}

    /**
     * The variant this build uses.
     *
     * @throws GradleException naming the allowed values, if the property holds any other value
     */
    public static String of(Project project) {
        String variant = project.getProviders().gradleProperty(PROPERTY).getOrElse(DEFAULT);
        if (!ALLOWED.contains(variant)) {
            throw new GradleException("-P" + PROPERTY + "=" + variant + " is not a test-mod variant; the allowed "
                    + "values are " + String.join(" and ", ALLOWED) + " (absent means " + DEFAULT + ").");
        }
        return variant;
    }

    /** The variant's source tree, {@code common/src/testmod<Variant>/java} under the root project. */
    public static File sourceDir(Project project, String variant) {
        String capitalized = variant.substring(0, 1).toUpperCase(Locale.ROOT) + variant.substring(1);
        return project.getRootProject().file("common/src/testmod" + capitalized + "/java");
    }

    /** The archive classifier of the variant's test-mod jars: none for the default, the variant's name otherwise. */
    public static String classifier(String variant) {
        return DEFAULT.equals(variant) ? "" : variant;
    }
}
