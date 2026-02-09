lexer grammar CoolLexer;

tokens { ERROR }

@header{
    package cool.lexer;
}

@members{
    private void raiseError(String msg) {
        setText(msg);
        setType(ERROR);
    }
}

// Keywords
CLASS : 'class';
ELSE : 'else';
FI : 'fi';
IF : 'if';
IN : 'in';
INHERITS : 'inherits';
ISVOID : 'isvoid';
LET : 'let';
LOOP : 'loop';
POOL : 'pool';
THEN : 'then';
WHILE : 'while';
CASE : 'case';
ESAC : 'esac';
NEW : 'new';
OF : 'of';
NOT : 'not';

// Primitive values
TRUE : 't' [rR] [uU] [eE];
FALSE : 'f' [aA] [lL] [sS] [eE];

// Operators and punctuation
LPAREN : '(';
RPAREN : ')';
LBRACE : '{';
RBRACE : '}';
SEMI : ';';
COLON : ':';
COMMA : ',';
DOT : '.';
AT : '@';
TILDE : '~';
PLUS : '+';
MINUS : '-';
MULT : '*';
DIV : '/';
LT : '<';
LE : '<=';
EQUAL : '=';
ASSIGN : '<-';
DARROW : '=>';

// Identifiers
TYPE : [A-Z][a-zA-Z0-9_]*;
ID : [a-z][a-zA-Z0-9_]*;

// Literals
INT : [0-9]+;

STRING : '"' ( '\\' . | ~[\\"\n] | '\\\n' )* '"';

// Comments
LINE_COMMENT : '--' ~[\n]* -> skip;

BLOCK_COMMENT : '(*' .*? '*)' -> skip;

// Whitespace
WS : [ \n\f\r\t]+ -> skip; 