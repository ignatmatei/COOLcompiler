parser grammar CoolParser;

options {
    tokenVocab = CoolLexer;
}

@header{
    package cool.parser;
}

program
    :   (classDefine SEMI)+ EOF
    ;

classDefine
    :   CLASS type=TYPE (INHERITS parent=TYPE)? LBRACE (feature SEMI)* RBRACE
    ;

feature
    :   name=ID LPAREN (formal (COMMA formal)*)? RPAREN COLON type=TYPE LBRACE body=expr RBRACE    # method
    |   name=ID COLON type=TYPE (ASSIGN init=expr)?                                                # attribute
    ;

formal
    :   name=ID COLON type=TYPE
    ;

expr
    :   expr (AT type=TYPE)? DOT method=ID LPAREN (expr (COMMA expr)*)? RPAREN                    # explicitDispatch
    |   method=ID LPAREN (expr (COMMA expr)*)? RPAREN                                               # implicitDispatch
    |   IF cond=expr THEN thenBranch=expr ELSE elseBranch=expr FI                                  # if
    |   WHILE cond=expr LOOP body=expr POOL                                                         # while
    |   LBRACE (expr SEMI)+ RBRACE                                                                  # block
    |   LET letVariable (COMMA letVariable)* IN body=expr                                           # let
    |   CASE cond=expr OF (branch SEMI)+ ESAC                                                       # case
    |   NEW type=TYPE                                                                               # new
    |   ISVOID e=expr                                                                               # isvoid
    |   TILDE e=expr                                                                                # negate
    |   e1=expr MULT e2=expr                                                                        # mult
    |   e1=expr DIV e2=expr                                                                         # div
    |   e1=expr PLUS e2=expr                                                                        # plus
    |   e1=expr MINUS e2=expr                                                                       # minus
    |   e1=expr LT e2=expr                                                                          # lessThan
    |   e1=expr LE e2=expr                                                                          # lessEqual
    |   e1=expr EQUAL e2=expr                                                                       # equal
    |   NOT e=expr                                                                                  # not
    |   LPAREN e=expr RPAREN                                                                        # paren
    |   name=ID ASSIGN e=expr                                                                       # assign
    |   name=ID                                                                                     # id
    |   INT                                                                                         # int
    |   STRING                                                                                      # string
    |   TRUE                                                                                        # true
    |   FALSE                                                                                       # false
    ;

letVariable
    :   name=ID COLON type=TYPE (ASSIGN init=expr)?
    ;

branch
    :   name=ID COLON type=TYPE DARROW body=expr
    ; 
