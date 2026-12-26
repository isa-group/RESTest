package planted;

/** A Javadoc. */ // expect: blockComment
class Comments {

    /* A block comment. */ // expect: blockComment
    void blockComment() {
    }

    /**/ // expect: blockComment
    void emptyBlockComment() {
    }
}
