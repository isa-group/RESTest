package planted;

class CommentLookalikes {

    // A line comment that holds a URL: https://example.org/a/*/b/**/c
    private static final String URL = "https://example.org/a/*/b/**/c";

    private static final String OPENINGS_AND_CLOSING = "/* /** */";

    private static final char[] CHARACTERS = {'/', '*', '*', '/'};

    private static final String TEXT_BLOCK = """
            /** not a Javadoc */
            /* not a comment */
            """;
}
