package at.jku.dke.task_app.dfm.controllers;

import at.jku.dke.task_app.dfm.dto.DfmGraphDto;
import at.jku.dke.task_app.dfm.dto.DfmParseErrorDto;
import at.jku.dke.task_app.dfm.dto.DfmParseErrorsDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DfmPreviewControllerTest {
    private final DfmPreviewController delegate = new DfmPreviewController(messages());
    private final Preview controller = new Preview();

    // calls without the Accept-Language header
    private final class Preview {
        ResponseEntity<?> parse(String source) {
            return delegate.parse(source, null);
        }
    }

    private static MessageSource messages() {
        var source = new ReloadableResourceBundleMessageSource();
        source.setBasenames("classpath:messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setFallbackToSystemLocale(false);
        return source;
    }

    @Test
    void parseReturnsGraphForValidModel() {
        var response = controller.parse("""
            fact Sales { Revenue; {descriptive} Salesperson; };
            dimension Time { Time - Day - Month - Year; };
            Sales - Time;
            """);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        var graph = assertInstanceOf(DfmGraphDto.class, response.getBody());
        assertTrue(graph.nodes().stream().anyMatch(n -> n.type() == DfmGraphDto.NodeType.FACT
            && n.details().contains("Revenue")));
        assertTrue(graph.nodes().stream().anyMatch(n -> n.label().equals("Salesperson")
            && n.type() == DfmGraphDto.NodeType.DESCRIPTIVE));
        assertTrue(graph.nodes().stream().anyMatch(n -> n.label().equals("Day")));
        assertTrue(graph.edges().stream().anyMatch(e -> e.connectionType().equals("SIMPLE")));
    }

    @Test
    void parseAcceptsLineComments() {
        var response = controller.parse("""
            // model
            fact Sales { Revenue; }; // measure
            dimension Time { Time - Month; };
            Sales - Time; // connection
            """);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(DfmGraphDto.class, response.getBody());
    }

    @Test
    void parseReturnsConnectionLabelsInGraph() {
        var response = controller.parse("""
            fact Sales { Revenue; };
            dimension Customer { customer -[customercity]- city; };
            Sales - Customer;
            """);

        var graph = assertInstanceOf(DfmGraphDto.class, response.getBody());
        assertTrue(graph.edges().stream().anyMatch(e -> "customercity".equals(e.label())));
    }

    @Test
    void parseReturnsParallelFactConnections() {
        var response = controller.parse("""
            fact Invoice { quantity; };
            dimension Customer { customer; };
            Invoice (-[shipping]-) Customer;
            Invoice =[billing]= Customer;
            """);
        var graph = assertInstanceOf(DfmGraphDto.class, response.getBody());
        var shipping = graph.edges().stream().filter(e -> "shipping".equals(e.label())).findFirst().orElseThrow();
        var billing = graph.edges().stream().filter(e -> "billing".equals(e.label())).findFirst().orElseThrow();
        assertEquals(shipping.source(), billing.source());
        assertEquals(shipping.target(), billing.target());
        assertTrue(shipping.optional());
        assertEquals("MULTIPLE", billing.connectionType());
    }

    @Test
    void parseReturnsRecursiveHierarchyAsSelfLoop() {
        var response = controller.parse("""
            fact Sales { profit; };
            dimension SalesRepresentative { salesRepresentative -[supervisor]-> salesRepresentative; };
            Sales - SalesRepresentative;
            """);

        var graph = assertInstanceOf(DfmGraphDto.class, response.getBody());
        var loop = graph.edges().stream().filter(e -> "supervisor".equals(e.label())).findFirst().orElseThrow();
        assertEquals(loop.source(), loop.target());
        assertEquals("CONVERGENCE", loop.connectionType());
    }

    @Test
    void parseReturnsRecursiveHierarchyWithoutRoleAsUnlabeledSelfLoop() {
        var response = controller.parse("""
            fact Sales { profit; };
            dimension SalesRepresentative { salesRepresentative -> salesRepresentative; };
            Sales - SalesRepresentative;
            """);

        var graph = assertInstanceOf(DfmGraphDto.class, response.getBody());
        var loop = graph.edges().stream().filter(e -> e.source().equals(e.target())).findFirst().orElseThrow();
        assertNull(loop.label());
        assertEquals("CONVERGENCE", loop.connectionType());
    }

    @Test
    void parseReturnsSharedAndCrossNodes() {
        var response = controller.parse("""
            fact Sales { profit; };
            hierarchy VAT { VAT - vatClass; };
            hierarchy city { city - country - {cross} VAT; };
            dimension city { {shared} city; };
            dimension customer { customer -[customerCity]- {shared} city; };
            dimension product { product - category - {cross} VAT; };
            Sales -[storeCity]- city;
            Sales - customer;
            Sales - product;
            """);

        var graph = assertInstanceOf(DfmGraphDto.class, response.getBody());
        assertTrue(graph.nodes().stream().anyMatch(n -> n.label().equals("city")
            && n.type() == DfmGraphDto.NodeType.SHARED));
        var vat = graph.nodes().stream().filter(n -> n.label().equals("VAT")).findFirst().orElseThrow();
        assertEquals(DfmGraphDto.NodeType.CROSS, vat.type());
        assertEquals(2, graph.edges().stream().filter(e -> e.target().equals(vat.id())).count());
        assertTrue(graph.edges().stream().anyMatch(e -> "storeCity".equals(e.label())));
    }

    @Test
    void parseRejectsHierarchyWithASingleIncomingConnection() {
        var response = controller.parse("hierarchy h { a; };\ndimension d {\n  d - {shared} h;\n};");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertTrue(error.message().contains("only one connection"));
        assertEquals(3, error.line());
        assertEquals(16, error.column());
    }

    @Test
    void parseRejectsSecondFact() {
        var response = controller.parse("fact A { x; };\nfact B { y; };");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertTrue(error.message().contains("only have one fact"));
        assertEquals(2, error.line());
        assertEquals(1, error.column());
    }

    @Test
    void parseAcceptsOneReferenceWithSeveralRolesFromTheFact() {
        var response = controller.parse("""
            fact Invoice { quantity; };
            hierarchy Customer { Customer - City; };
            dimension Customer { {shared} Customer; };
            Invoice -[shipping]- Customer;
            Invoice -[billing]- Customer;
            """);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        var graph = assertInstanceOf(DfmGraphDto.class, response.getBody());
        assertEquals(2, graph.edges().stream().filter(e -> e.label() != null).count());
    }

    @Test
    void parseReturnsPositionForUndeclaredHierarchy() {
        var response = controller.parse("dimension d { d - {shared} missing; };");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertTrue(error.message().contains("Hierarchy 'missing' is not declared"));
        assertEquals(1, error.line());
        assertEquals(28, error.column());
    }

    @Test
    void parseRejectsMultipleRecursiveConnection() {
        var response = controller.parse("dimension a {\n  a =[role]= a;\n};");
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertTrue(error.message().contains("recursive connection cannot be multiple"));
        assertEquals(2, error.line());
        assertEquals(14, error.column());
    }

    @Test
    void parseRejectsRecursiveConnectionWithoutConvergence() {
        var response = controller.parse("dimension a {\n  a - a;\n};");
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertTrue(error.message().contains("recursive connection must be a convergence; write 'a -> a'"));
        assertEquals(2, error.line());
        assertEquals(7, error.column());
    }

    @Test
    void parseReturnsBadRequestForInvalidModel() {
        var response = controller.parse("not a valid DFM model");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertTrue(error.message() != null && !error.message().isBlank());
    }

    @Test
    void parseReturnsAllErrorsOfTheModel() {
        var response = controller.parse("fact F { a b; c; d e; };\ndimension D { x y; };");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var errors = assertInstanceOf(DfmParseErrorsDto.class, response.getBody()).errors();
        assertEquals(3, errors.size());
        assertEquals(1, errors.get(0).line());
        assertEquals(11, errors.get(0).column());
        assertEquals(1, errors.get(1).line());
        assertEquals(19, errors.get(1).column());
        assertEquals(2, errors.get(2).line());
        assertEquals(17, errors.get(2).column());
        errors.forEach(error -> assertTrue(!error.message().contains("(line"), error.message()));
    }

    @Test
    void parseReturnsNoPositionForEmptyModel() {
        var response = controller.parse("  ");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertNull(error.line());
        assertNull(error.column());
    }

    @Test
    void parseRejectsOversizedModel() {
        var response = controller.parse("x".repeat(5001));

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, response.getStatusCode());
        var errors = assertInstanceOf(DfmParseErrorsDto.class, response.getBody()).errors();
        assertEquals(1, errors.size());
        assertNull(errors.get(0).line());
    }

    @Test
    void fragmentEndpointAcceptsFragmentsThatAreNotCompleteModels() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(delegate).build();
        var source = "hierarchy h { a; }; dimension d { d - {shared} h; };";

        assertEquals(HttpStatus.BAD_REQUEST, controller.parse(source).getStatusCode());
        mvc.perform(post("/api/dfm/parse-fragment").contentType(MediaType.TEXT_PLAIN).content(source))
            .andExpect(status().isNoContent())
            .andExpect(content().string(""));
        assertEquals(HttpStatus.NO_CONTENT, delegate.parseFragment(
            "fact F { x; }; dimension D { D - level; };", null).getStatusCode());
        assertEquals(HttpStatus.NO_CONTENT, delegate.parseFragment("hierarchy h { a; };", null).getStatusCode());
    }

    @Test
    void fragmentEndpointReturnsLocalizedErrorsAndSizeLimit() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(delegate).build();
        mvc.perform(post("/api/dfm/parse-fragment").contentType(MediaType.TEXT_PLAIN)
                .header("Accept-Language", "de").content("fact F { a b; c; d e; };"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors.length()").value(2))
            .andExpect(jsonPath("$.errors[0].message").value("Nach dem Faktfeld wurde ';' erwartet."))
            .andExpect(jsonPath("$.errors[0].line").value(1))
            .andExpect(jsonPath("$.errors[0].column").value(11))
            .andExpect(jsonPath("$.errors[0].endColumn").value(11))
            .andExpect(jsonPath("$.errors[0].sourceFragment").value("a b;"))
            .andExpect(jsonPath("$.errors[0].suggestedCorrection").value("a; b;"));
        mvc.perform(post("/api/dfm/parse-fragment").contentType(MediaType.TEXT_PLAIN)
                .header("Accept-Language", "de").content("x".repeat(5001)))
            .andExpect(status().isPayloadTooLarge())
            .andExpect(jsonPath("$.errors[0].message")
                .value("Das DFM-Modell darf höchstens 5000 Zeichen enthalten."));
    }

    @Test
    void fragmentEndpointStillEnforcesModelRules() {
        assertEquals(HttpStatus.NO_CONTENT,
            delegate.parseFragment("dimension Time { day - month; week - year; };", "en").getStatusCode());
        var response = delegate.parseFragment("dimension Time { day - month - day; };", "en");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("CYCLE_LEVELS", firstError(response).code());
    }

    private static DfmParseErrorDto firstError(ResponseEntity<?> response) {
        return assertInstanceOf(DfmParseErrorsDto.class, response.getBody()).errors().get(0);
    }

    @Test
    void parseReturnsEnglishErrorsWithoutLanguageHeader() {
        var error = firstError(delegate.parse("fact F { a b; };", null));

        assertEquals("Expected ';' after fact field.", error.message());
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "de-AT", "de-DE,de;q=0.9,en;q=0.8", "fr;q=0.9, de;q=0.8"})
    void parseReturnsGermanErrorsForGermanLanguageHeader(String header) {
        var response = delegate.parse("fact F { a b; };", header);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        var error = firstError(response);
        assertEquals("Nach dem Faktfeld wurde ';' erwartet.", error.message());
        assertEquals(1, error.line());
        assertEquals(11, error.column());
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "en-US,de;q=0.5", "fr", "*", "", "  ", "not a language;;q=x", "de;q=0"})
    void parseReturnsEnglishErrorsForOtherOrInvalidLanguageHeaders(String header) {
        var error = firstError(delegate.parse("fact F { a b; };", header));

        assertEquals("Expected ';' after fact field.", error.message());
    }

    @Test
    void parseTranslatesAllErrorsAndTheSizeLimit() {
        var errors = assertInstanceOf(DfmParseErrorsDto.class,
            delegate.parse("fact F { a b; c; d e; };\ndimension D { x y; };", "de").getBody()).errors();
        var tooLarge = delegate.parse("x".repeat(5001), "de");

        assertEquals(3, errors.size());
        errors.forEach(error -> assertTrue(error.message().contains("wurde") && error.message().contains("erwartet"),
            error.message()));
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, tooLarge.getStatusCode());
        assertEquals("Das DFM-Modell darf höchstens 5000 Zeichen enthalten.", firstError(tooLarge).message());
        assertEquals("The DFM model must not exceed 5000 characters.",
            firstError(delegate.parse("x".repeat(5001), "en")).message());
    }
}
