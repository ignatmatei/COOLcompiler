# Cool Compiler - Syntactic Analysis & Code Generation

## Table of Contents
1. [Overview](#overview)
2. [Architecture](#architecture)
3. [Syntactic Analysis](#syntactic-analysis)
4. [Code Generation Architecture](#code-generation-architecture)
5. [Data Structures for Code Generation](#data-structures-for-code-generation)
6. [Data Section Generation](#data-section-generation)
7. [Text Section Generation](#text-section-generation)
8. [Expression Code Generation](#expression-code-generation)
9. [Control Flow Code Generation](#control-flow-code-generation)
10. [Method Dispatch](#method-dispatch)
11. [Memory Layout](#memory-layout)
12. [Key Algorithms](#key-algorithms)

---

## Overview

The Cool compiler uses **ANTLR4** for syntactic analysis (lexing and parsing) and generates **MIPS assembly code** as output. The compilation pipeline consists of:

1. **Lexical Analysis**: Tokenizes source code into tokens
2. **Syntactic Analysis**: Builds Abstract Syntax Tree (AST) from tokens
3. **Semantic Analysis**: Validates program semantics (covered in SEMANTIC_ANALYSIS.md)
4. **Code Generation**: Generates MIPS assembly from validated AST

This document focuses on steps 1, 2, and 4.

---

## Architecture

### Compilation Pipeline

```
┌─────────────────────────────────────────────────────────────┐
│                    Lexical Analysis                          │
│            (CoolLexer.g4 → CoolLexer.java)                  │
│  - Tokenizes source code                                    │
│  - Handles keywords, identifiers, literals, comments        │
│  - Produces token stream                                    │
└─────────────────────────────────────────────────────────────┘
                            ↓
┌─────────────────────────────────────────────────────────────┐
│                    Syntactic Analysis                        │
│           (CoolParser.g4 → CoolParser.java)                 │
│  - Builds Abstract Syntax Tree (AST)                        │
│  - Enforces grammar rules                                   │
│  - Handles operator precedence                              │
└─────────────────────────────────────────────────────────────┘
                            ↓
┌─────────────────────────────────────────────────────────────┐
│                   Semantic Analysis                          │
│        (ResolutionPassesVisitor + TypeCheckingVisitor)      │
│  - 3-pass semantic validation                               │
│  - Type checking and symbol resolution                      │
└─────────────────────────────────────────────────────────────┘
                            ↓
┌─────────────────────────────────────────────────────────────┐
│                    Code Generation                           │
│                  (CodeGenVisitor.java)                       │
│  - Generates MIPS assembly                                  │
│  - Data section: constants, prototypes, dispatch tables     │
│  - Text section: init routines, methods                     │
└─────────────────────────────────────────────────────────────┘
```

### Multi-File Compilation

The compiler supports multiple input files:

```
ALGORITHM: main(args)
─────────────────────────────────────────────────────────────
INPUT:  args - Array of file names
OUTPUT: MIPS assembly code or error messages

1. For each file in args:
   a. Create lexer from file input
   b. Create parser from token stream
   c. Parse program (produces parse tree)
   d. Add parse tree classes to global tree
   e. Record file names for error reporting
   f. Track lexical/syntax errors

2. If lexical/syntax errors exist:
   - Print "Compilation halted"
   - Return

3. Initialize symbol table with basic classes

4. Run semantic analysis (3 passes)
   - Pass 1: Class hierarchy validation
   - If errors: Print "Compilation halted" and return
   - Pass 2: Define attributes and methods
   - Pass 3: Type checking (runs even if Pass 2 has errors)

5. If semantic errors exist:
   - Print "Compilation halted"
   - Return

6. Generate MIPS code:
   - Create CodeGenVisitor
   - Generate code from global AST
   - Print MIPS assembly to stdout
```

---

## Syntactic Analysis

### Lexical Analysis

The lexer (CoolLexer.g4) tokenizes source code using **regular expressions**.

#### Token Categories

```
Keywords:
  class, else, fi, if, in, inherits, isvoid, let, loop, pool,
  then, while, case, esac, new, of, not

Boolean Literals:
  true  → t[rR][uU][eE]  (case-insensitive except first letter)
  false → f[aA][lL][sS][eE]

Operators:
  ( ) { } ; : , . @ ~ + - * / < <= = <- =>

Identifiers:
  TYPE → [A-Z][a-zA-Z0-9_]*  (class names)
  ID   → [a-z][a-zA-Z0-9_]*  (variable/method names)

Literals:
  INT    → [0-9]+
  STRING → '"' ( '\\' . | ~[\\"\n] | '\\\n' )* '"'

Comments (skipped):
  LINE_COMMENT  → '--' ~[\n]*
  BLOCK_COMMENT → '(*' .*? '*)'

Whitespace (skipped):
  WS → [ \n\f\r\t]+
```

#### String Literal Handling

```
ALGORITHM: processEscapeSequences(str)
─────────────────────────────────────────────────────────────
INPUT:  str - Raw string content (without quotes)
OUTPUT: Processed string with escape sequences resolved

1. Initialize result = empty StringBuilder

2. For i = 0 to str.length() - 1:
   a. If str[i] == '\\' and i + 1 < str.length():
      - next = str[i + 1]
      - Switch on next:
        - 'n': append '\n', i++
        - 't': append '\t', i++
        - 'b': append '\b', i++
        - 'f': append '\f', i++
        - default: append next, i++

   b. Else:
      - append str[i]

3. Return result.toString()
```

**Example**:
```cool
"Hello\nWorld\t!"  →  tokenized as STRING
                   →  processed to: Hello
                                    World   !
```

### Syntactic Analysis (Parsing)

The parser (CoolParser.g4) builds an Abstract Syntax Tree using **Context-Free Grammar**.

#### Grammar Structure

```
Program:
  program → (classDefine SEMI)+ EOF

Class Definition:
  classDefine → CLASS TYPE (INHERITS TYPE)? LBRACE (feature SEMI)* RBRACE

Features (Methods and Attributes):
  feature → ID LPAREN formals? RPAREN COLON TYPE LBRACE expr RBRACE  # method
          | ID COLON TYPE (ASSIGN expr)?                             # attribute

Formals:
  formal → ID COLON TYPE

Expressions:
  expr → expr (AT TYPE)? DOT ID LPAREN args? RPAREN  # explicitDispatch
       | ID LPAREN args? RPAREN                       # implicitDispatch
       | IF expr THEN expr ELSE expr FI               # if
       | WHILE expr LOOP expr POOL                    # while
       | LBRACE (expr SEMI)+ RBRACE                   # block
       | LET letVariable (COMMA letVariable)* IN expr # let
       | CASE expr OF (branch SEMI)+ ESAC             # case
       | NEW TYPE                                     # new
       | ISVOID expr                                  # isvoid
       | TILDE expr                                   # negate
       | expr MULT expr                               # mult
       | expr DIV expr                                # div
       | expr PLUS expr                               # plus
       | expr MINUS expr                              # minus
       | expr LT expr                                 # lessThan
       | expr LE expr                                 # lessEqual
       | expr EQUAL expr                              # equal
       | NOT expr                                     # not
       | LPAREN expr RPAREN                           # paren
       | ID ASSIGN expr                               # assign
       | ID                                           # id
       | INT | STRING | TRUE | FALSE                  # literals
```

#### Operator Precedence and Associativity

ANTLR4 uses **rule ordering** to determine precedence (top = highest):

```
Precedence Table (highest to lowest):
─────────────────────────────────────────────────────────────
1. Explicit dispatch         expr.method()
2. Implicit dispatch         method()
3. Control flow              if, while, block, let, case
4. Object operations         new, isvoid
5. Unary operators           ~ (negate), not
6. Multiplicative            *, /          (left-associative)
7. Additive                  +, -          (left-associative)
8. Relational                <, <=, =      (non-associative)
9. Assignment                <-            (right-associative)
10. Primary                  id, literals, parentheses
```

**Key Design Decision**: Assignment has **low precedence** to ensure expressions like:
```cool
x <- y.f()  →  parses as: x <- (y.f())
```
Not as: `(x <- y).f()` which would be incorrect.

#### Parse Tree to AST

ANTLR4 automatically creates a parse tree with **labeled alternatives**:

```antlr
expr
    : expr DOT method=ID LPAREN args? RPAREN    # explicitDispatch
    | name=ID ASSIGN e=expr                     # assign
    ...
```

Creates context classes:
- `ExplicitDispatchContext` with field `method`
- `AssignContext` with fields `name` and `e`

These contexts form the AST that visitors traverse.

---

## Code Generation Architecture

### CodeGenVisitor Overview

The `CodeGenVisitor` extends `CoolParserBaseVisitor<String>` and generates MIPS assembly by:

1. **Pre-analysis**: Collect classes, assign tags, compute offsets
2. **Data section generation**: Constants, prototypes, dispatch tables
3. **Text section generation**: Init routines and method implementations

### Code Generation Pipeline

```
ALGORITHM: generate(programCtx)
─────────────────────────────────────────────────────────────
INPUT:  programCtx - Root of AST
OUTPUT: Complete MIPS assembly code

1. Initialize basic class symbols:
   - objectClass, ioClass, intClass, stringClass, boolClass

2. Collect all classes in inheritance order:
   - collectClasses(programCtx)
   - Uses DFS to order classes: parent before children

3. Assign class tags (0, 1, 2, ...):
   - assignClassTags()
   - Compute min/max tags for case statements

4. Compute attribute and method offsets:
   - computeOffsets()
   - Attributes: starting at offset 12 (after header)
   - Methods: in dispatch table order

5. Pre-populate default constants:
   - int_const0, str_const0, bool_const0, bool_const1
   - Collect all filenames as string constants

6. Generate data section:
   - generateDataSection(programCtx)

7. Generate text section:
   - generateTextSection(programCtx)

8. Return dataSection + textSection
```

---

## Data Structures for Code Generation

### Constant Tables

The code generator maintains maps for constants to avoid duplicates:

```java
// Maps for tracking constants
private Map<Integer, String> intConstants = new LinkedHashMap<>();
private Map<String, String> stringConstants = new LinkedHashMap<>();
private Map<Boolean, String> boolConstants = new LinkedHashMap<>();
```

**Algorithm: getIntConstant(value)**
```
INPUT:  value - Integer value
OUTPUT: Label for constant (e.g., "int_const3")

1. If intConstants contains value:
   - Return existing label

2. Else:
   - label = "int_const" + intConstants.size()
   - intConstants.put(value, label)
   - Return label
```

### Class Metadata

```java
// Class information
private List<ClassSymbol> allClasses = new ArrayList<>();
private Map<String, Integer> classTags = new LinkedHashMap<>();
private Map<String, Integer> classMinTags = new LinkedHashMap<>();
private Map<String, Integer> classMaxTags = new LinkedHashMap<>();
private Map<String, List<AttributeSymbol>> classAttributes = new LinkedHashMap<>();
```

### Local Variable Tracking

```java
// Variable tracking for stack offsets
private Map<String, Integer> localOffsets = new HashMap<>();
private int currentLocalOffset;
```

**Usage**: Maps variable names to their stack frame offsets:
- Positive offsets: formal parameters (at $fp + 12, $fp + 16, ...)
- Negative offsets: let variables (at $fp - 4, $fp - 8, ...)

---

## Data Section Generation

The data section contains:
1. Global declarations
2. Class tags
3. String constants
4. Integer constants
5. Boolean constants
6. Class name table
7. Class object table
8. Prototype objects
9. Dispatch tables
10. Heap start marker

### Algorithm: generateDataSection

```
ALGORITHM: generateDataSection(programCtx)
─────────────────────────────────────────────────────────────
1. Emit header:
   .data
   .align 2

2. Emit global declarations:
   .globl class_nameTab
   .globl Int_protObj
   .globl String_protObj
   .globl bool_const0
   .globl bool_const1
   .globl Main_protObj

3. Emit class tags:
   _int_tag:    .word <tag for Int>
   _string_tag: .word <tag for String>
   _bool_tag:   .word <tag for Bool>

4. Collect all literals from AST:
   - collectLiterals(programCtx)
   - Visit all expressions, collect INT and STRING tokens

5. Generate string constants:
   - For each (value, label) in stringConstants:
     - generateStringConstant(label, value)

6. Generate int constants:
   - For each (value, label) in intConstants:
     - generateIntConstant(label, value)

7. Generate bool constants:
   - generateBoolConstant("bool_const0", false)
   - generateBoolConstant("bool_const1", true)

8. Generate class name table:
   class_nameTab:
     .word str_const<N>  (for each class in order)

9. Generate class object table:
   class_objTab:
     .word ClassName_protObj
     .word ClassName_init
     (for each class)

10. Generate prototype objects:
    - For each class: generatePrototypeObject(class)

11. Generate dispatch tables:
    - For each class: generateDispatchTable(class)

12. Emit heap start marker:
    .globl heap_start
    heap_start:
      .word 0
```

### String Constant Generation

```
ALGORITHM: generateStringConstant(label, value)
─────────────────────────────────────────────────────────────
INPUT:  label - Constant label (e.g., "str_const5")
        value - String value

OUTPUT: MIPS data for string object

String Object Layout:
  Word 0: Class tag (String tag)
  Word 1: Object size in words
  Word 2: Dispatch table pointer
  Word 3: Pointer to Int object containing length
  Word 4+: String data (null-terminated, aligned)

1. Emit label:
   <label>:

2. Emit class tag:
   .word <String_tag>

3. Compute size:
   - stringWords = (value.length / 4) + 1
   - size = 3 (header) + 1 (length) + stringWords

4. Emit size:
   .word <size>

5. Emit dispatch table pointer:
   .word String_dispTab

6. Emit length as Int constant:
   lengthLabel = getIntConstant(value.length)
   .word <lengthLabel>

7. Emit string data with escape sequences:
   .asciiz "<escaped_string>"
   .align 2
```

**Example**:
```
str_const2:
    .word   3               # String tag
    .word   6               # Size: 3 + 1 + 2
    .word   String_dispTab
    .word   int_const5      # Length = 5
    .asciiz "Hello"
    .align  2
```

### Integer Constant Generation

```
ALGORITHM: generateIntConstant(label, value)
─────────────────────────────────────────────────────────────
Int Object Layout:
  Word 0: Class tag (Int tag)
  Word 1: Object size = 4
  Word 2: Dispatch table pointer
  Word 3: Integer value

1. Emit:
   <label>:
     .word <Int_tag>
     .word 4
     .word Int_dispTab
     .word <value>
```

### Prototype Object Generation

```
ALGORITHM: generatePrototypeObject(class)
─────────────────────────────────────────────────────────────
PURPOSE: Create template object for "new" expression

Object Layout:
  Word 0: Class tag
  Word 1: Object size
  Word 2: Dispatch table pointer
  Word 3+: Attributes (with default values)

1. Emit label:
   <ClassName>_protObj:

2. Emit tag:
   .word <class_tag>

3. Compute size:
   - attrs = getAllAttributes(class)
   - size = 3 + attrs.size()
   - Special cases:
     - String: size = 5 (header + length + empty string)
     - Int/Bool: size = 4 (header + value)

4. Emit size:
   .word <size>

5. Emit dispatch table pointer:
   .word <ClassName>_dispTab

6. Emit default attribute values:
   - For each attribute in attrs:
     - If type == Int:    .word int_const0
     - If type == String: .word str_const0
     - If type == Bool:   .word bool_const0
     - Else:              .word 0  (null pointer)
```

### Dispatch Table Generation

```
ALGORITHM: generateDispatchTable(class)
─────────────────────────────────────────────────────────────
PURPOSE: Table of method pointers for dynamic dispatch

1. Emit label:
   <ClassName>_dispTab:

2. Get all methods (including inherited):
   methods = getAllMethods(class)

3. For each method in methods:
   ownerClass = method.getOwnerClass().getName()
   .word <ownerClass>.<methodName>

NOTE: Overridden methods have same offset as parent's method
```

**Example**:
```
A_dispTab:
    .word Object.abort
    .word Object.type_name
    .word Object.copy
    .word A.foo
    .word A.bar

B_dispTab:  (B inherits A, overrides foo)
    .word Object.abort
    .word Object.type_name
    .word Object.copy
    .word B.foo         # Same offset as A.foo
    .word A.bar         # Inherited
    .word B.baz         # New method
```

---

## Text Section Generation

The text section contains:
1. Global declarations for init routines and Main.main
2. Init routines for each class
3. Method implementations

### Class Initialization Routine

```
ALGORITHM: generateInitRoutine(class, programCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Initialize object attributes

1. Emit label:
   <ClassName>_init:

2. Prologue (save registers):
   addiu $sp $sp -12       # Allocate stack frame
   sw    $fp 12($sp)       # Save frame pointer
   sw    $s0 8($sp)        # Save callee-saved register
   sw    $ra 4($sp)        # Save return address
   addiu $fp $sp 4         # Set new frame pointer
   move  $s0 $a0           # Save self in $s0

3. Call parent init:
   If class has parent:
     jal <ParentClass>_init

4. Initialize attributes defined in this class:
   For each attribute with initialization expression:
     a. Set up scope with self
     b. Generate code for init expression (result in $a0)
     c. Store result in attribute:
        sw $a0 <attr_offset>($s0)

5. Epilogue (restore registers):
   move  $a0 $s0           # Return self
   lw    $fp 12($sp)       # Restore frame pointer
   lw    $s0 8($sp)        # Restore callee-saved register
   lw    $ra 4($sp)        # Restore return address
   addiu $sp $sp 12        # Deallocate stack frame
   jr    $ra               # Return
```

**Example**:
```mips
A_init:
    # Prologue
    addiu $sp $sp -12
    sw    $fp 12($sp)
    sw    $s0 8($sp)
    sw    $ra 4($sp)
    addiu $fp $sp 4
    move  $s0 $a0

    # Call parent init
    jal   Object_init

    # Initialize x : Int <- 5
    la    $a0 int_const5
    sw    $a0 12($s0)

    # Epilogue
    move  $a0 $s0
    lw    $fp 12($sp)
    lw    $s0 8($sp)
    lw    $ra 4($sp)
    addiu $sp $sp 12
    jr    $ra
```

### Method Implementation

```
ALGORITHM: generateMethod(methodCtx)
─────────────────────────────────────────────────────────────
1. Emit label:
   <ClassName>.<methodName>:

2. Prologue:
   addiu $sp $sp -12       # Allocate stack frame
   sw    $fp 12($sp)       # Save frame pointer
   sw    $s0 8($sp)        # Save $s0 (self pointer)
   sw    $ra 4($sp)        # Save return address
   addiu $fp $sp 4         # Set new frame pointer
   move  $s0 $a0           # Save self in $s0

3. Set up scope:
   - Create new scope with class attribute scope as parent
   - Add self to scope (type = currentClass)
   - Add formal parameters to scope:
     - Formals are at $fp + 12 + i*4
     - Store offsets in localOffsets map

4. Generate method body:
   visit(methodCtx.body)
   (Result will be in $a0)

5. Epilogue:
   lw    $fp 12($sp)       # Restore frame pointer
   lw    $s0 8($sp)        # Restore $s0
   lw    $ra 4($sp)        # Restore return address
   addiu $sp $sp 12        # Deallocate stack frame

   # Pop formal parameters (callee pops in Cool)
   If formals.size() > 0:
     addiu $sp $sp <formals.size() * 4>

   jr    $ra               # Return
```

**Calling Convention**:
- Caller pushes arguments right-to-left (last arg first)
- Caller passes self in `$a0`
- Callee pops arguments before returning
- Return value in `$a0`

---

## Expression Code Generation

Each expression type generates MIPS code that leaves the result in `$a0`.

### Literals

#### Integer Literal

```
ALGORITHM: visitInt(intCtx)
─────────────────────────────────────────────────────────────
1. value = parseInt(intCtx.INT().getText())
2. label = getIntConstant(value)
3. Emit:
   la $a0 <label>
```

#### String Literal

```
ALGORITHM: visitString(stringCtx)
─────────────────────────────────────────────────────────────
1. value = stringCtx.STRING().getText()
2. Remove quotes: value = value[1..-1]
3. Process escape sequences: value = processEscapeSequences(value)
4. label = getStringConstant(value)
5. Emit:
   la $a0 <label>
```

#### Boolean Literal

```
ALGORITHM: visitTrue / visitFalse
─────────────────────────────────────────────────────────────
Emit:
  la $a0 bool_const1    # for true
  la $a0 bool_const0    # for false
```

### Identifier

```
ALGORITHM: visitId(idCtx)
─────────────────────────────────────────────────────────────
1. name = idCtx.name.getText()

2. If name == "self":
   Emit: move $a0 $s0
   Return

3. If name in localOffsets (formal or let variable):
   offset = localOffsets.get(name)
   Emit: lw $a0 <offset>($fp)
   Return

4. Else (it's an attribute):
   attr = currentScope.lookup(name)
   Emit: lw $a0 <attr.offset>($s0)
```

### Assignment

```
ALGORITHM: visitAssign(assignCtx)
─────────────────────────────────────────────────────────────
1. name = assignCtx.name.getText()

2. Generate code for expression:
   visit(assignCtx.e)
   (Result in $a0)

3. Store result:
   If name in localOffsets:
     offset = localOffsets.get(name)
     Emit: sw $a0 <offset>($fp)

   Else (it's an attribute):
     attr = currentScope.lookup(name)
     Emit: sw $a0 <attr.offset>($s0)

4. Note: $a0 still contains the value (assignment evaluates to RHS)
```

### Arithmetic Operations

#### Addition

```
ALGORITHM: visitPlus(plusCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Compute e1 + e2, result is NEW Int object

1. Evaluate e1:
   visit(e1)
   Emit: sw   $a0 0($sp)        # Save e1 result
         addiu $sp $sp -4

2. Evaluate e2:
   visit(e2)
   (Result in $a0)

3. Create new Int object (copy e2):
   Emit: jal Object.copy

4. Perform addition:
   Emit: lw  $t1 4($sp)         # Load e1 pointer
         lw  $t1 12($t1)        # Get e1's value
         lw  $t2 12($a0)        # Get e2's value
         add $t1 $t1 $t2        # Add
         sw  $t1 12($a0)        # Store in new object

5. Clean up stack:
   Emit: addiu $sp $sp 4

6. Result in $a0
```

**Key Insight**: Arithmetic operations create NEW objects to preserve immutability of Int objects.

#### Subtraction, Multiplication, Division

Similar to addition, but use `sub`, `mul`, `div` instructions.

### Comparison Operations

#### Less Than

```
ALGORITHM: visitLessThan(ltCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Compare e1 < e2, result is Bool object

1. Evaluate e1:
   visit(e1)
   Emit: sw   $a0 0($sp)        # Save e1
         addiu $sp $sp -4

2. Evaluate e2:
   visit(e2)

3. Extract integer values and compare:
   label = getUniqueLabel()
   Emit: lw  $t1 4($sp)         # Load e1 pointer
         lw  $t1 12($t1)        # Get e1's value
         lw  $t2 12($a0)        # Get e2's value
         la  $a0 bool_const1    # Assume true
         blt $t1 $t2 <label>    # Branch if e1 < e2
         la  $a0 bool_const0    # False case
   <label>:

4. Clean up stack:
   Emit: addiu $sp $sp 4
```

#### Equality

```
ALGORITHM: visitEqual(equalCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Compare e1 = e2 (handles pointer and value equality)

1. Evaluate e1:
   visit(e1)
   Emit: sw   $a0 0($sp)
         addiu $sp $sp -4

2. Evaluate e2:
   visit(e2)

3. Compare:
   label = getUniqueLabel()
   Emit: lw   $t1 4($sp)        # e1 pointer
         move $t2 $a0           # e2 pointer
         la   $a0 bool_const1   # Assume true
         beq  $t1 $t2 <label>   # If same pointer, equal
         la   $a1 bool_const0   # Load false for value comparison
         jal  equality_test     # Runtime test (for Int, String, Bool)
   <label>:

4. Clean up stack:
   Emit: addiu $sp $sp 4
```

**Note**: `equality_test` is a runtime function that compares Int, String, Bool values.

### Unary Operations

#### Negation (Bitwise NOT)

```
ALGORITHM: visitNegate(negateCtx)
─────────────────────────────────────────────────────────────
1. Evaluate expression:
   visit(e)

2. Create copy and negate:
   Emit: jal Object.copy        # Copy Int object
         lw  $t1 12($a0)        # Get value
         neg $t1 $t1            # Negate
         sw  $t1 12($a0)        # Store back
```

#### Logical NOT

```
ALGORITHM: visitNot(notCtx)
─────────────────────────────────────────────────────────────
1. Evaluate expression:
   visit(e)

2. Negate boolean:
   label = getUniqueLabel()
   Emit: lw   $t1 12($a0)       # Get bool value (0 or 1)
         la   $a0 bool_const1   # Assume true
         beqz $t1 <label>       # If value was 0, result is true
         la   $a0 bool_const0   # Else false
   <label>:
```

#### IsVoid

```
ALGORITHM: visitIsvoid(isvoidCtx)
─────────────────────────────────────────────────────────────
1. Evaluate expression:
   visit(e)

2. Check if null:
   label = getUniqueLabel()
   Emit: move $t1 $a0           # Save result
         la   $a0 bool_const1   # Assume true (is void)
         beqz $t1 <label>       # If null, is void
         la   $a0 bool_const0   # Not void
   <label>:
```

### Object Creation

```
ALGORITHM: visitNew(newCtx)
─────────────────────────────────────────────────────────────
1. typeName = newCtx.type.getText()

2. If typeName == "SELF_TYPE":
   # Dynamic allocation based on self's type
   Emit: lw    $t1 0($s0)       # Load self's class tag
         la    $t2 class_objTab # Load object table
         sll   $t1 $t1 3        # tag * 8 (each entry is 2 words)
         addu  $t2 $t2 $t1      # Get entry address
         sw    $t2 0($sp)       # Save entry pointer
         addiu $sp $sp -4
         lw    $a0 0($t2)       # Load protObj pointer
         jal   Object.copy      # Copy prototype
         lw    $t2 4($sp)       # Restore entry pointer
         addiu $sp $sp 4
         lw    $t2 4($t2)       # Load init pointer
         jalr  $t2              # Call init

3. Else (static type):
   Emit: la  $a0 <typeName>_protObj
         jal Object.copy
         jal <typeName>_init

4. Result (initialized object) in $a0
```

**Key Insight**: SELF_TYPE requires runtime dispatch to determine the actual class.

---

## Control Flow Code Generation

### If Expression

```
ALGORITHM: visitIf(ifCtx)
─────────────────────────────────────────────────────────────
1. Allocate labels:
   elseLabel = getUniqueLabel()
   endLabel = getUniqueLabel()

2. Evaluate condition:
   visit(cond)

3. Branch on condition:
   Emit: lw   $t1 12($a0)       # Get bool value
         beqz $t1 <elseLabel>   # If false, goto else

4. Then branch:
   visit(thenBranch)
   Emit: j <endLabel>

5. Else branch:
   Emit: <elseLabel>:
   visit(elseBranch)

6. End:
   Emit: <endLabel>:

7. Result in $a0 (from then or else branch)
```

### While Loop

```
ALGORITHM: visitWhile(whileCtx)
─────────────────────────────────────────────────────────────
1. Allocate labels:
   loopLabel = getUniqueLabel()
   endLabel = getUniqueLabel()

2. Loop start:
   Emit: <loopLabel>:

3. Evaluate condition:
   visit(cond)

4. Check condition:
   Emit: lw   $t1 12($a0)
         beqz $t1 <endLabel>    # If false, exit loop

5. Loop body:
   visit(body)
   Emit: j <loopLabel>          # Repeat

6. Loop end:
   Emit: <endLabel>:
         li $a0 0               # While evaluates to void (0)
```

### Block

```
ALGORITHM: visitBlock(blockCtx)
─────────────────────────────────────────────────────────────
1. For each expr in block:
   visit(expr)

2. Result in $a0 (last expression's value)
```

### Let Expression

```
ALGORITHM: visitLet(letCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Introduce local variables with scope

1. Save current scope:
   savedScope = currentScope
   currentScope = new Scope(currentScope)
   savedOffset = currentLocalOffset

2. For each let variable:
   a. Allocate stack space:
      Emit: addiu $sp $sp -4
      currentLocalOffset -= 4
      localOffsets.put(varName, currentLocalOffset)

   b. Initialize variable:
      If variable has init expression:
        visit(init)             # Result in $a0
      Else:
        # Default initialization
        If type == Int:    la $a0 int_const0
        If type == String: la $a0 str_const0
        If type == Bool:   la $a0 bool_const0
        Else:              li $a0 0

   c. Store on stack:
      Emit: sw $a0 <currentLocalOffset>($fp)

   d. Add to scope:
      varSym = new VariableSymbol(varName)
      varSym.setType(type)
      currentScope.add(varSym)

3. Evaluate body:
   visit(body)
   (Result in $a0)

4. Deallocate let variables:
   Emit: addiu $sp $sp <numVars * 4>

5. Clean up:
   For each let variable:
     localOffsets.remove(varName)
   currentLocalOffset = savedOffset
   currentScope = savedScope

6. Result in $a0 (body's value)
```

**Key Point**: Variables are evaluated BEFORE being added to scope, preventing self-reference:
```cool
let x : Int <- x + 1 in ...  -- ERROR: x undefined in init
```

---

## Method Dispatch

### Implicit Dispatch (self.method())

```
ALGORITHM: visitImplicitDispatch(dispatchCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Call method on self

1. Evaluate and push arguments (reverse order):
   For i = args.size() - 1 down to 0:
     visit(args[i])
     Emit: sw   $a0 0($sp)
           addiu $sp $sp -4

2. Load receiver (self):
   Emit: move $a0 $s0

3. Check for dispatch on void:
   label = getUniqueLabel()
   Emit: bnez $a0 <label>
         # Handle void dispatch
         la   $a0 <filename_string>
         li   $t1 <line_number>
         jal  _dispatch_abort
   <label>:

4. Lookup method and dispatch:
   method = currentClass.lookupMethod(methodName)
   methodOffset = method.getOffset()

   Emit: lw   $t1 8($a0)        # Load dispatch table pointer
         lw   $t1 <methodOffset>($t1)  # Load method pointer
         jalr $t1               # Call method

5. Result in $a0 (callee already popped arguments)
```

### Explicit Dispatch (expr.method())

```
ALGORITHM: visitExplicitDispatch(dispatchCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Call method on arbitrary expression

1. Evaluate and push arguments (reverse order):
   For i = args.size() - 1 down to 1:
     visit(args[i])
     Emit: sw   $a0 0($sp)
           addiu $sp $sp -4

2. Evaluate receiver:
   visit(args[0])

3. Check for dispatch on void:
   label = getUniqueLabel()
   Emit: bnez $a0 <label>
         la   $a0 <filename_string>
         li   $t1 <line_number>
         jal  _dispatch_abort
   <label>:

4. Determine dispatch type:

   A. Static dispatch (expr@Type.method()):
      staticType = dispatchCtx.type.getText()
      method = staticClass.lookupMethod(methodName)
      Emit: la  $t1 <staticType>_dispTab     # Direct dispatch table
            lw  $t1 <methodOffset>($t1)      # Load method pointer
            jalr $t1

   B. Dynamic dispatch (expr.method()):
      method = findMethod(methodName)        # Search all classes
      Emit: lw  $t1 8($a0)                   # Load receiver's dispatch table
            lw  $t1 <methodOffset>($t1)      # Load method pointer
            jalr $t1

5. Result in $a0
```

**Static vs Dynamic Dispatch**:
- **Static** (`@Type`): Uses Type's dispatch table, enables calling parent methods
- **Dynamic**: Uses receiver's actual type's dispatch table (polymorphism)

### Case Expression

```
ALGORITHM: visitCase(caseCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Type-based pattern matching with dynamic dispatch

1. Evaluate case expression:
   visit(cond)

2. Check for case on void:
   label = getUniqueLabel()
   Emit: bnez $a0 <label>
         la   $a0 <filename_string>
         li   $t1 <line_number>
         jal  _case_abort2
   <label>:

3. Save case value on stack:
   Emit: addiu $sp $sp -4
   caseValueOffset = currentLocalOffset - 4
   currentLocalOffset -= 4
   Emit: sw $a0 <caseValueOffset>($fp)

4. Sort branches by specificity (most specific first):
   Sort by: classMaxTag[type] - classMinTag[type]
   (Smaller range = more specific = fewer descendants)

5. For each branch (in sorted order):
   nextLabel = getUniqueLabel()

   a. Load case value's class tag:
      Emit: lw $a0 <caseValueOffset>($fp)
            lw $t1 0($a0)               # Get tag

   b. Check if tag matches branch type:
      minTag = classMinTags[branchType]
      maxTag = classMaxTags[branchType]

      Emit: li  $t2 <minTag>
            blt $t1 $t2 <nextLabel>    # tag < minTag, skip
            li  $t2 <maxTag>
            bgt $t1 $t2 <nextLabel>    # tag > maxTag, skip

   c. Matched! Execute branch:
      # Load case value and store as branch variable
      Emit: lw    $a0 <caseValueOffset>($fp)
            sw    $a0 0($sp)
            addiu $sp $sp -4

      # Add branch variable to scope
      Create new scope
      localOffsets.put(branchVarName, currentLocalOffset)

      # Generate branch body
      visit(branch.body)

      # Clean up
      Emit: addiu $sp $sp 4
      Remove from scope

      Emit: j <endLabel>

   d. Not matched:
      Emit: <nextLabel>:

6. No match - runtime error:
   Emit: lw  $a0 <caseValueOffset>($fp)
         jal _case_abort

7. End:
   Emit: <endLabel>:
         addiu $sp $sp 4            # Pop case value
   currentLocalOffset += 4

8. Result in $a0 (matched branch's value)
```

**Key Algorithm**: Branch sorting ensures correct specificity order:
```cool
class A {};
class B inherits A {};
class C inherits B {};

case x of
  a : A => ...;  # Range: [A_tag, C_tag] = 3
  b : B => ...;  # Range: [B_tag, C_tag] = 2  <-- Check first
  c : C => ...;  # Range: [C_tag, C_tag] = 1  <-- Check second
esac;
```

---

## Memory Layout

### Object Layout

Every Cool object has the following structure:

```
─────────────────────────────────────────────────────────────
Word 0:  Class Tag (integer identifying the class)
Word 1:  Object Size (in 4-byte words)
Word 2:  Dispatch Table Pointer
Word 3+: Attributes (including inherited ones)
─────────────────────────────────────────────────────────────
```

**Example**:
```cool
class Point {
    x : Int;
    y : Int;
};
```

```
Point object in memory:
─────────────────────────────────────────────────────────────
Offset 0:  <Point tag>
Offset 4:  5               (size: 3 words header + 2 attributes)
Offset 8:  Point_dispTab
Offset 12: int_const0      (x attribute)
Offset 16: int_const0      (y attribute)
─────────────────────────────────────────────────────────────
```

### Stack Frame Layout

Each method activation has a stack frame:

```
─────────────────────────────────────────────────────────────
              ...                      High addresses
         ┌──────────┐
  $fp+16 │  Arg 2   │  (if 2 formals)
         ├──────────┤
  $fp+12 │  Arg 1   │  (first formal)
         ├──────────┤
  $fp+8  │ (old $fp)│  ← $fp points here
         ├──────────┤
  $fp+4  │  old $s0 │
         ├──────────┤
  $fp+0  │  old $ra │
         ├──────────┤
  $fp-4  │  Local 1 │  (let variable)
         ├──────────┤
  $fp-8  │  Local 2 │
         ├──────────┤
              ...                      Low addresses
─────────────────────────────────────────────────────────────
```

**Register Usage**:
- `$a0`: Return value / function argument (self)
- `$s0`: Saved self pointer (preserved across calls)
- `$fp`: Frame pointer (base of current frame)
- `$sp`: Stack pointer (top of stack)
- `$ra`: Return address
- `$t1, $t2`: Temporary registers

### Calling Convention

```
Caller responsibilities:
1. Evaluate arguments right-to-left
2. Push arguments on stack (last arg first)
3. Load receiver (self) into $a0
4. Call method (jal or jalr)
5. Use return value in $a0

Callee responsibilities:
1. Save $fp, $s0, $ra
2. Set up new frame pointer
3. Execute method body
4. Place return value in $a0
5. Restore $fp, $s0, $ra
6. Pop formal parameters from stack
7. Return (jr $ra)
```

---

## Key Algorithms

### Class Tag Assignment

```
ALGORITHM: assignClassTags()
─────────────────────────────────────────────────────────────
PURPOSE: Assign unique integer tags to classes for type checking

1. Assign tags in order:
   For i = 0 to allClasses.size() - 1:
     classTags.put(allClasses[i].name, i)

2. Compute min/max tags for case statements:
   For each class C in allClasses:
     minTag = classTags[C]
     maxTag = minTag

     # Find all subclasses
     For each class D in allClasses:
       If D.isSubclassOf(C):
         tag = classTags[D]
         minTag = min(minTag, tag)
         maxTag = max(maxTag, tag)

     classMinTags.put(C.name, minTag)
     classMaxTags.put(C.name, maxTag)
```

**Purpose of min/max tags**: Efficient case branch matching
```
If tag >= minTag AND tag <= maxTag, then object is instance of type
```

### Offset Computation

```
ALGORITHM: computeOffsets()
─────────────────────────────────────────────────────────────
PURPOSE: Assign memory offsets to attributes and methods

For each class C:

  1. Collect all attributes (including inherited):
     hierarchy = [Object, ..., Parent, C]
     allAttrs = []
     For each class in hierarchy:
       allAttrs.addAll(classAttributes[class])

  2. Assign attribute offsets:
     For i = 0 to allAttrs.size() - 1:
       allAttrs[i].setOffset(12 + i * 4)

     (12 = 3 words * 4 bytes for header)

  3. Collect all methods (with overriding):
     methods = getAllMethods(C)
     (Overridden methods keep parent's position)

  4. Assign method offsets in dispatch table:
     For i = 0 to methods.size() - 1:
       methods[i].setOffset(i * 4)
```

### Literal Collection

```
ALGORITHM: collectLiterals(programCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Find all integer and string literals in AST

1. Create anonymous visitor
2. Override visitInt:
   - Parse integer value
   - Call getIntConstant(value) to register
3. Override visitString:
   - Parse string value
   - Remove quotes
   - Process escape sequences
   - Call getStringConstant(value) to register
4. Walk entire AST
```

**Why needed**: Must generate constants before code that references them.

### Class Collection and Ordering

```
ALGORITHM: collectClasses(programCtx)
─────────────────────────────────────────────────────────────
PURPOSE: Order classes for correct initialization

1. Add basic classes in order:
   allClasses = [Object, IO, Int, String, Bool]

2. Collect user-defined classes:
   For each class definition:
     - Add ClassSymbol to userClasses
     - Collect attributes defined in class

3. Sort user classes in depth-first order:
   visited = {}
   For each class in userClasses:
     If not visited:
       dfsClass(class, visited, allClasses)

─────────────────────────────────────────────────────────────
ALGORITHM: dfsClass(class, visited, result)
─────────────────────────────────────────────────────────────
PURPOSE: Depth-first traversal of inheritance tree

1. Mark class as visited

2. For each other class:
   If other.parent == class and not visited:
     dfsClass(other, visited, result)

3. Add class to result
```

**Result**: Classes ordered such that children appear before parents in the list (post-order DFS).

**Purpose**: Ensures parent classes are initialized before children in class_objTab.

---

## Summary

This implementation demonstrates:

### Syntactic Analysis
- **ANTLR4-based lexer and parser** for automated grammar processing
- **Labeled alternatives** for clean AST traversal
- **Operator precedence** through rule ordering
- **Multi-file compilation** with unified AST

### Code Generation
- **Two-phase generation**: Data section, then text section
- **Object-oriented MIPS**: Objects with tags, dispatch tables, prototypes
- **Stack-based local storage** with frame pointers
- **Constant pooling** to avoid duplicates
- **Dynamic dispatch** with class tags for polymorphism
- **Case statement optimization** with tag ranges
- **SELF_TYPE support** through class object tables
- **Comprehensive runtime** with abort functions for errors

### Memory Management
- **Prototype-based object creation** (new = copy + init)
- **Immutable basic types** (Int, String, Bool)
- **Reference semantics** for all objects
- **Stack discipline** for local variables and activation frames

The result is a complete compiler that translates Cool programs to executable MIPS assembly code while preserving object-oriented semantics and Cool's type system guarantees.
