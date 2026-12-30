package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WhichOperationsTest {

    private static final Operation LIST_PETS = Operation.of(HttpMethod.GET, "/pets");
    private static final Operation ADD_PET = Operation.of(HttpMethod.POST, "/pets");
    private static final Operation DELETE_PET = Operation.of(HttpMethod.DELETE,
            "/pets/{petId}", List.of(petId()));
    private static final Operation SEARCH = Operation.of(HttpMethod.POST, "/pets/search");

    private static io.restest.core.model.Parameter petId() {
        return io.restest.core.model.Parameter.of("petId",
                io.restest.core.model.ParameterLocation.PATH, true,
                io.restest.core.schema.StringSchema.of());
    }

    @Test
    void everything_keeps_every_operation() {
        assertThat(WhichOperations.everything().narrowsAnything()).isFalse();
        assertThat(WhichOperations.everything().matches(ADD_PET)).isTrue();
        assertThat(WhichOperations.of(Set.of(), Set.of()))
                .describedAs("a filter that narrows nothing is the same thing as no filter")
                .isSameAs(WhichOperations.everything());
    }

    @Test
    void keeping_to_the_safe_methods_of_http_loses_a_search_by_post() {
        WhichOperations safeOnly = WhichOperations.of(WhichOperations.SAFE, Set.of());

        assertThat(safeOnly.matches(LIST_PETS)).isTrue();
        assertThat(safeOnly.matches(ADD_PET)).isFalse();
        assertThat(safeOnly.matches(DELETE_PET)).isFalse();
        assertThat(safeOnly.matches(SEARCH))
                .describedAs("an API that searches with POST is perfectly ordinary, and one of "
                        + "the five in the priority corpus does exactly that: keeping to the safe "
                        + "methods loses it, and calling the filter 'read-only' would be a lie")
                .isFalse();
    }

    @Test
    void an_operation_is_named_by_its_identifier_or_by_its_method_and_path() {
        Operation named = Operation.of(HttpMethod.GET, "/pets/{petId}", List.of(petId()))
                .withId(io.restest.core.model.OperationId.of("getPetById"));

        assertThat(WhichOperations.of(Set.of(), Set.of("getPetById")).matches(named))
                .describedAs("the identifier the document declares")
                .isTrue();
        assertThat(WhichOperations.of(Set.of(), Set.of("GET /pets/{petId}")).matches(named))
                .describedAs("or the method and path, which anybody can read off the document "
                        + "without checking whether an identifier is there at all")
                .isTrue();
        assertThat(WhichOperations.of(Set.of(), Set.of("getPet")).matches(named)).isFalse();
    }

    @Test
    void an_operation_must_match_both_the_methods_and_the_names_kept() {
        WhichOperations both = WhichOperations.of(Set.of(HttpMethod.GET), Set.of("POST /pets"));

        assertThat(both.matches(ADD_PET))
                .describedAs("named, but not a GET")
                .isFalse();
        assertThat(both.matches(LIST_PETS))
                .describedAs("a GET, but not named")
                .isFalse();
    }

    @Test
    void a_name_the_api_does_not_have_is_reported() {
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(LIST_PETS, ADD_PET));

        assertThat(WhichOperations.of(Set.of(), List.of("GET /pets", "getOwner", "deleteOwner"))
                .namesNothingMatches(pets))
                .describedAs("in the order they were written, which is how their author will "
                        + "find them in the file")
                .containsExactly("getOwner", "deleteOwner");
        assertThat(WhichOperations.of(Set.of(), List.of("GET /pets")).namesNothingMatches(pets))
                .isEmpty();
    }

    @Test
    void an_operation_the_document_could_not_be_read_for_is_still_one_the_api_has() {
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(LIST_PETS)).withIssues(List.of(
                io.restest.core.model.SpecificationIssue.skipped("paths./owners/{ownerId}.get",
                        io.restest.core.model.OperationId.of("getOwner"),
                        "the operation could not be represented: it has no parameter to fill "
                                + "'ownerId'")));

        assertThat(WhichOperations.of(Set.of(), List.of("getOwner", "deleteOwner"))
                .namesNothingMatches(pets))
                .describedAs("the run names getOwner as one it could not test, so the plan's "
                        + "author must not also be told the API has no such operation")
                .containsExactly("deleteOwner");
    }
}
