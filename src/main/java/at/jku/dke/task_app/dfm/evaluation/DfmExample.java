package at.jku.dke.task_app.dfm.evaluation;

import at.jku.dke.dfm.core.parser.DfmParseError;

enum DfmExample {
    MODEL("fact Booking { amount; }; dimension Book { Book - Genre; }; Booking - Book;"),
    FACT("fact Booking { amount; };"),
    NAME(null),
    SURPLUS(null),
    MEASURE("fact Booking { amount; quantity; };"),
    FIELD("fact Booking { amount; quantity; };"),
    DESCRIPTIVE("fact Booking { amount; {descriptive} receipt; };"),
    LEVEL_DESCRIPTIVE("dimension Book { Book - Genre; Book - {descriptive} title; };"),
    DIMENSION("dimension Book { Book - Genre; };"),
    PATH("dimension Day { Day - Month - Year; Day - Week; };"),
    CHAIN("dimension Book { Book - Genre; Book - Publisher; };"),
    LEVEL("dimension City { City - Region - Country; };"),
    ORDER("dimension Day { Day - Month - Year; };"),
    CONNECTION("fact Booking { amount; }; dimension Book { Book - Genre; }; Booking - Book;"),
    FACT_ROLE("fact Booking { amount; }; dimension Person { Person - City; }; Booking -[buyer]- Person;"),
    FACT_OPTIONAL("fact Booking { amount; }; dimension Person { Person - City; }; Booking (-) Person;"),
    FACT_MULTIPLE("fact Booking { amount; }; dimension Person { Person - City; }; Booking = Person;"),
    OPTIONAL("dimension Book { Book (-) Subtitle; Book - (Series) - Publisher; };"),
    MULTIPLE("dimension Book { Book = Author; };"),
    ROLE("dimension Book { Book -[writtenBy]- Author; };"),
    RECURSION("dimension Employee { Employee -[manager]-> Employee; };"),
    CONVERGENCE("dimension Day { Day - Month -> Year; Day - Week -> Year; };"),
    SHARED("hierarchy City { City - Country; }; dimension Shop { Shop - {shared} City; }; "
        + "dimension Depot { Depot - {shared} City; };"),
    CROSS("hierarchy Rate { Rate; }; dimension Item { Item - {cross} Rate; }; "
        + "dimension Area { Area - {cross} Rate; };");

    /** The example model; {@code null} if the hint needs no example. */
    final String source;

    DfmExample(String source) {
        this.source = source;
    }

    static DfmExample forSyntax(DfmParseError error) {
        return switch (error.code()) {
            case "CONNECTION_RECURSIVE_MULTIPLE", "CONNECTION_RECURSIVE_CONVERGENCE" -> RECURSION;
            case "LEVEL_CONVERGENCE_TOO_MANY", "LEVEL_CONVERGENCE_SINGLE", "LEVEL_CONVERGENCE_MISSING",
                 "LEVEL_CONVERGENCE_PLAIN" -> CONVERGENCE;
            case "FACT_FIELD_DUPLICATE", "EXPECTED_FACT_FIELD_NAME", "EXPECTED_SEMICOLON_FACT_FIELD" -> FIELD;
            case "MARKER_UNKNOWN_FACT", "EXPECTED_FACT_MARKER", "EXPECTED_RBRACE_FACT_MARKER" -> DESCRIPTIVE;
            case "LEVEL_DESCRIPTIVE_NOT_LAST", "MARKER_UNKNOWN_LEVEL", "EXPECTED_LEVEL_MARKER",
                 "EXPECTED_RBRACE_LEVEL_MARKER" -> LEVEL_DESCRIPTIVE;
            case "CONNECTION_DESCRIPTION_AFTER_ARROW", "EXPECTED_CONNECTION_DESCRIPTION",
                 "EXPECTED_RBRACKET_DESCRIPTION", "EXPECTED_LABEL_END_EQUALS", "EXPECTED_LABEL_END_DASH" -> ROLE;
            case "EXPECTED_RPAREN_LEVEL", "EXPECTED_RPAREN_CONNECTION", "LEVEL_REFERENCE_OPTIONAL",
                 "EXPECTED_CONNECTOR_AFTER_PAREN" -> OPTIONAL;
            case "EXPECTED_SEMICOLON_CONNECTION", "CONNECTION_FACT_NOT_FOUND", "CONNECTION_DIMENSION_NOT_FOUND", "CONNECTION_DUPLICATE",
                 "CONNECTION_CONVERGENCE_NOT_ALLOWED", "CONNECTION_CONVERGENCE_CLOSING",
                 "EXPECTED_CONNECTOR_FACT_DIMENSION", "EXPECTED_DIMENSION_IN_CONNECTION", "DIMENSION_NOT_CONNECTED" -> CONNECTION;
            case "HIERARCHY_DUPLICATE", "HIERARCHY_NOT_DECLARED", "HIERARCHY_MIXED_USE", "HIERARCHY_INCOMING_NONE",
                 "HIERARCHY_INCOMING_ONE", "HIERARCHY_SELF_REFERENCE", "HIERARCHY_NEVER_REFERENCED", "HIERARCHY_WITHOUT_CHAIN",
                 "HIERARCHY_STARTS_WITH_REFERENCE", "HIERARCHY_CHAIN_START", "LEVEL_REFERENCE_NOT_LAST",
                 "BLOCK_UNCLOSED_HIERARCHY", "EXPECTED_HIERARCHY_NAME", "EXPECTED_LBRACE_HIERARCHY" ->
                error.message().contains("{cross}") ? CROSS : SHARED;
            case "DIMENSION_DUPLICATE", "DIMENSION_WITHOUT_CHAIN", "BLOCK_UNCLOSED_DIMENSION", "EXPECTED_DIMENSION_NAME",
                 "EXPECTED_LBRACE_DIMENSION" -> DIMENSION;
            case "CHAIN_REPEATED", "CYCLE_LEVELS", "LEVEL_NAME_NOT_UNIQUE" -> PATH;
            case "EXPECTED_SEMICOLON_CHAIN", "EXPECTED_CHAIN", "EXPECTED_LEVEL_NAME", "EXPECTED_CONNECTOR_AFTER_LEVEL",
                 "EXPECTED_LEVEL_AFTER_CONNECTION" -> CHAIN;
            case "BLOCK_UNCLOSED_FACT", "EXPECTED_FACT_NAME", "EXPECTED_LBRACE_FACT", "MODEL_MULTIPLE_FACTS" -> FACT;
            default -> MODEL;
        };
    }
}
