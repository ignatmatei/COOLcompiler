# Cool Compiler - Semantic Analysis Implementation

## Table of Contents
1. [Overview](#overview)
2. [Architecture](#architecture)
3. [Data Structures](#data-structures)
4. [Pass 1: Class Hierarchy Validation](#pass-1-class-hierarchy-validation)
5. [Pass 2: Symbol Definition](#pass-2-symbol-definition)
6. [Pass 3: Type Checking](#pass-3-type-checking)
7. [SELF_TYPE Implementation](#self_type-implementation)
8. [Error Handling](#error-handling)
9. [Key Algorithms](#key-algorithms)

---

## Overview

The semantic analysis phase validates the semantic correctness of Cool programs after parsing. It ensures:
- Classes are defined correctly with proper inheritance
- Variables, methods, and attributes are declared before use
- Type constraints are satisfied (assignments, method calls, operations)
- SELF_TYPE is used correctly

The implementation uses a **three-pass architecture** to handle forward references and complex dependencies.

---

## Architecture

### Three-Pass Design

The semantic analysis is divided into three sequential passes:

```
┌──────────────────────────────────────────────────────────────┐
│                         Pass 1                                │
│              Class Hierarchy Validation                       │
│  - Verify all classes are defined                            │
│  - Check inheritance relationships                           │
│  - Detect cycles in inheritance graph                        │
│  - Validate no inheritance from Int, String, Bool            │
└──────────────────────────────────────────────────────────────┘
                            ↓
┌──────────────────────────────────────────────────────────────┐
│                         Pass 2                                │
│              Symbol Definition & Validation                   │
│  - Define all attributes in classes                          │
│  - Define all methods with signatures                        │
│  - Check attribute/method redefinition rules                 │
│  - Validate method overriding constraints                    │
└──────────────────────────────────────────────────────────────┘
                            ↓
┌──────────────────────────────────────────────────────────────┐
│                         Pass 3                                │
│                    Type Checking                             │
│  - Check attribute initialization types                      │
│  - Check method body return types                           │
│  - Type check all expressions                               │
│  - Validate method dispatch arguments                       │
└──────────────────────────────────────────────────────────────┘
```

### Why Three Passes?

1. **Pass 1 First**: Must establish inheritance relationships before processing members
2. **Pass 2 Second**: Must define all symbols before type-checking expressions
3. **Pass 3 Last**: Can only type-check once all symbols are known

---

## Data Structures

### Symbol Hierarchy

```
Symbol (abstract)
├── TypeSymbol (abstract)
│   ├── ClassSymbol
│   ├── SelfType
│   └── ErrorType
├── MethodSymbol
├── AttributeSymbol
├── VariableSymbol
└── FormalSymbol
```

### ClassSymbol

The most important data structure, representing a Cool class:

```java
public class ClassSymbol extends TypeSymbol {
    private ClassSymbol parent;              // Superclass
    private Scope attributeScope;            // Scope containing attributes
    private Map<String, MethodSymbol> methods; // Methods defined in this class

    // Key methods:
    public Symbol lookupAttribute(String name);  // Search this class and parents
    public MethodSymbol lookupMethod(String name); // Search this class and parents
    public boolean isSubclassOf(ClassSymbol other);
}
```

**Inheritance Chain**: `ClassSymbol` maintains a parent pointer, creating a linked list:
```
C → B → A → Object → null
```

### Scope Hierarchy

Scopes are organized in a tree structure:

```
Global Scope (Object, IO, Int, String, Bool, SELF_TYPE)
    │
    ├── Class A Attribute Scope
    │       │
    │       ├── Method f Scope (formals + self)
    │       └── Method g Scope (formals + self)
    │
    └── Class B Attribute Scope
            │
            └── Method h Scope
                    │
                    └── Let Expression Scope
                            │
                            └── Nested Let Scope
```

### MethodSymbol

Represents method signatures:

```java
public class MethodSymbol extends Symbol {
    private List<FormalSymbol> formals;   // Parameters in order
    private TypeSymbol returnType;         // Return type (may be SELF_TYPE)
    private ClassSymbol ownerClass;        // Class defining this method
}
```

---

## Pass 1: Class Hierarchy Validation

### Algorithm: Cycle Detection

Uses **topological sort** to detect cycles in inheritance:

```
ALGORITHM: detectCycle()
─────────────────────────────────────────────────────────────
INPUT:  classes - Map of class name to ClassSymbol
OUTPUT: true if cycle detected, false otherwise

1. Initialize:
   - visited = empty set
   - recStack = empty set (recursion stack)

2. For each class C in classes:
   - If C not in visited:
     - If hasCycleDFS(C, visited, recStack):
       - Report error
       - Return true

3. Return false

─────────────────────────────────────────────────────────────
ALGORITHM: hasCycleDFS(node, visited, recStack)
─────────────────────────────────────────────────────────────
INPUT:  node - Current ClassSymbol
        visited - Set of visited nodes
        recStack - Current recursion stack

OUTPUT: true if cycle found from node

1. Add node to visited
2. Add node to recStack

3. If node has parent:
   - parent = node.getParent()
   - If parent in recStack:
     - Return true (cycle detected!)
   - If parent not in visited:
     - If hasCycleDFS(parent, visited, recStack):
       - Return true

4. Remove node from recStack
5. Return false
```

**Example**:
```
Classes: A → B → C → B  (cycle!)

Trace:
1. Visit A: recStack = {A}
2. Visit B: recStack = {A, B}
3. Visit C: recStack = {A, B, C}
4. Visit B: B already in recStack → CYCLE DETECTED
```

### Class Validation Rules

```
ALGORITHM: validateClass(classCtx)
─────────────────────────────────────────────────────────────
1. Check class name not in {Int, String, Bool, SELF_TYPE, Object, IO}
   - Error: "Cannot redefine basic class"

2. If class has parent:
   a. Check parent exists in symbol table
      - Error: "Undefined parent class"

   b. Check parent not in {Int, String, Bool, SELF_TYPE}
      - Error: "Cannot inherit from basic class"

   c. Set classSymbol.parent = parentSymbol

3. Add classSymbol to global scope
```

---

## Pass 2: Symbol Definition

Pass 2 is split into **two sub-passes** to handle attribute inheritance checking.

### Pass 2a: Define Attributes and Methods

```
ALGORITHM: pass2a()
─────────────────────────────────────────────────────────────
For each class C in program:
  1. Set currentClass = C

  2. For each attribute A in C:
     - processAttributeDefinition(A)

  3. For each method M in C:
     - processMethod(M)
```

### Attribute Definition Algorithm

```
ALGORITHM: processAttributeDefinition(attrCtx)
─────────────────────────────────────────────────────────────
1. Extract attribute name

2. Validate name:
   - If name == "self":
     - Error: "Attribute with illegal name self"
     - Return

3. Check for local redefinition:
   - If currentClass.attributes.contains(name):
     - Error: "Class redefines attribute"
     - Return

4. Validate type:
   - Lookup type in global scope
   - If type not found:
     - Error: "Attribute with undefined type"
     - Return

5. Create AttributeSymbol:
   - attrSymbol = new AttributeSymbol(name)
   - attrSymbol.setType(typeSymbol)
   - currentClass.addAttribute(attrSymbol)
```

**Note**: We don't check inherited attributes yet, that's Pass 2b.

### Method Definition Algorithm

```
ALGORITHM: processMethod(methodCtx)
─────────────────────────────────────────────────────────────
1. Extract method name

2. Check local redefinition:
   - If currentClass.methods.contains(name):
     - Error: "Class redefines method"
     - Return

3. Validate return type:
   - Lookup returnType in global scope
   - If not found:
     - Error: "Method with undefined return type"
     - Return

4. Create MethodSymbol:
   - method = new MethodSymbol(name, currentClass)
   - method.setReturnType(returnType)

5. Process formals (parameters):
   - For each formal F:
     a. Validate name != "self"
     b. Validate type != "SELF_TYPE"
     c. Check for duplicate parameter names
     d. Validate type exists
     e. Create FormalSymbol and add to method

6. Check method overriding:
   - If parent class has method with same name:
     - VALIDATE_OVERRIDE(method, parentMethod)

7. Add method to currentClass
```

### Override Validation Algorithm

```
ALGORITHM: VALIDATE_OVERRIDE(newMethod, parentMethod)
─────────────────────────────────────────────────────────────
1. Check parameter count:
   - If newMethod.formals.size() != parentMethod.formals.size():
     - Error: "Overrides with different number of parameters"
     - Return

2. Check parameter types (in order):
   - For i = 0 to formals.size() - 1:
     - If newMethod.formals[i].type != parentMethod.formals[i].type:
       - Error: "Changes type of formal parameter"
       - Return

3. Check return type:
   - If newMethod.returnType != parentMethod.returnType:
     - Error: "Changes return type"
     - Return
```

**Important**: Type names must match exactly, including SELF_TYPE.

### Pass 2b: Check Attribute Inheritance

```
ALGORITHM: pass2b()
─────────────────────────────────────────────────────────────
For each class C in program:
  For each attribute A defined in C:
    - checkInheritedAttribute(A)

─────────────────────────────────────────────────────────────
ALGORITHM: checkInheritedAttribute(attrCtx)
─────────────────────────────────────────────────────────────
1. Get attribute name

2. If currentClass has parent:
   - inheritedAttr = parent.lookupAttribute(name)
   - If inheritedAttr != null:
     - Error: "Class redefines inherited attribute"
```

**Why separate pass?** All attributes must be defined before we can check inheritance, since `lookupAttribute` searches the parent chain.

---

## Pass 3: Type Checking

Pass 3 type-checks all expressions and validates type constraints.

### Type Checking Entry Point

```
ALGORITHM: pass3(programCtx)
─────────────────────────────────────────────────────────────
For each class C in program:
  1. Set currentClass = C

  2. Create attribute scope with self:
     - attrScope = new Scope(C.attributeScope)
     - selfSymbol = new VariableSymbol("self")
     - selfSymbol.setType(SELF_TYPE)
     - attrScope.add(selfSymbol)

  3. Type-check attribute initializations:
     - For each attribute A with initialization:
       - initType = typeCheck(A.init)
       - Check isSelfTypeCompatible(initType, A.type)

  4. Type-check method bodies:
     - For each method M defined in C:
       - methodScope = new Scope(C.attributeScope)
       - Add formals to methodScope
       - Add self to methodScope
       - bodyType = typeCheck(M.body)
       - Check isSelfTypeCompatible(bodyType, M.returnType)

5. Verify Main class exists with main method
```

### Expression Type Checking

Each expression type has a specific type-checking algorithm:

#### Assignment

```
ALGORITHM: typeCheck(ASSIGN)
─────────────────────────────────────────────────────────────
INPUT:  ID <- expr

1. Validate ID != "self":
   - Error: "Cannot assign to self"

2. Lookup ID in current scope:
   - If not found:
     - Error: "Undefined identifier"
     - Return exprType

3. Get variable type: varType

4. Type-check expression:
   - exprType = typeCheck(expr)

5. Check type compatibility:
   - If not ErrorType(exprType) and not ErrorType(varType):
     - If not isSelfTypeCompatible(exprType, varType):
       - Error: "Type of assigned expression incompatible"

6. Return exprType
```

#### Method Dispatch (Explicit)

```
ALGORITHM: typeCheck(EXPLICIT_DISPATCH)
─────────────────────────────────────────────────────────────
INPUT:  expr.method(arg1, ..., argN)
    OR  expr@Type.method(arg1, ..., argN)  [static dispatch]

1. Type-check receiver:
   - receiverType = typeCheck(expr)
   - receiverIsSelfType = (receiverType instanceof SelfType)

2. Determine dispatch class:
   a. If static dispatch (@Type):
      - Validate Type != "SELF_TYPE"
      - Lookup Type in global scope
      - Resolve receiverType to currentClass if SELF_TYPE
      - Check resolvedReceiver.isSubclassOf(Type)
      - dispatchClass = Type

   b. Else (dynamic dispatch):
      - If receiverType is SELF_TYPE:
        - dispatchClass = currentClass
      - Else:
        - dispatchClass = receiverType

3. Lookup method:
   - method = dispatchClass.lookupMethod(methodName)
   - If not found:
     - Error: "Undefined method"
     - Return Object

4. Validate argument count:
   - If args.length != method.formals.length:
     - Error: "Wrong number of arguments"

5. Type-check arguments:
   - For i = 0 to args.length - 1:
     - argType = typeCheck(args[i])
     - formalType = method.formals[i].type
     - If not isSubtype(argType, formalType):
       - Error: "Actual type incompatible with formal"

6. Handle SELF_TYPE in return:
   - returnType = method.returnType
   - If returnType is SELF_TYPE:
     - If receiverIsSelfType:
       - Return SELF_TYPE
     - Else:
       - Return receiverType (concrete type)
   - Else:
     - Return returnType
```

**Key Insight**: SELF_TYPE in method return resolves to the receiver's type:
```cool
class A {
    f() : SELF_TYPE { self };
};

class B inherits A { };

let b : B <- new B in
    b.f()  -- Type is B, not A or SELF_TYPE
```

#### If Expression

```
ALGORITHM: typeCheck(IF)
─────────────────────────────────────────────────────────────
INPUT:  if cond then thenExpr else elseExpr fi

1. Type-check condition:
   - condType = typeCheck(cond)
   - If condType != Bool:
     - Error: "If condition has wrong type"

2. Type-check branches:
   - thenType = typeCheck(thenExpr)
   - elseType = typeCheck(elseExpr)

3. Compute result type:
   - If thenType is SELF_TYPE and elseType is SELF_TYPE:
     - Return SELF_TYPE

   - Else:
     - Resolve SELF_TYPE to currentClass:
       - thenClass = (thenType is SELF_TYPE) ? currentClass : thenType
       - elseClass = (elseType is SELF_TYPE) ? currentClass : elseType

     - Return leastUpperBound(thenClass, elseClass)
```

#### Let Expression

```
ALGORITHM: typeCheck(LET)
─────────────────────────────────────────────────────────────
INPUT:  let x1:T1 <- init1, x2:T2 <- init2, ... in body

1. Create new scope:
   - letScope = new Scope(currentScope)

2. For each variable V in declaration order:
   a. Validate name != "self"

   b. Check type exists

   c. If V has initialization:
      - Evaluate initExpr in CURRENT scope (before adding V):
        - initType = typeCheck(initExpr)
      - Check isSelfTypeCompatible(initType, V.type)

   d. Add V to letScope:
      - varSymbol = new VariableSymbol(V.name)
      - varSymbol.setType(V.type)
      - letScope.add(varSymbol)

3. Type-check body in letScope:
   - currentScope = letScope
   - bodyType = typeCheck(body)
   - currentScope = saved

4. Return bodyType
```

**Critical**: Variables are added to scope AFTER their initialization is evaluated, preventing self-reference:
```cool
let x : Int <- x + 1 in ...  -- ERROR: x undefined in initialization
```

#### Arithmetic Operations

```
ALGORITHM: typeCheck(ARITHMETIC)
─────────────────────────────────────────────────────────────
INPUT:  expr1 op expr2  where op ∈ {+, -, *, /}

1. Type-check operands:
   - type1 = typeCheck(expr1)
   - type2 = typeCheck(expr2)

2. Validate left operand:
   - If type1 is SELF_TYPE or type1 != Int:
     - Error: "Operand has wrong type"

3. Validate right operand:
   - If type2 is SELF_TYPE or type2 != Int:
     - Error: "Operand has wrong type"

4. Return Int
```

**Note**: SELF_TYPE is explicitly rejected in arithmetic.

#### Case Expression

```
ALGORITHM: typeCheck(CASE)
─────────────────────────────────────────────────────────────
INPUT:  case expr of
          x1 : T1 => expr1;
          x2 : T2 => expr2;
          ...
        esac

1. Type-check discriminant:
   - exprType = typeCheck(expr)

2. Validate branches:
   - branchTypes = []
   - seenTypes = {}

   - For each branch B:
     a. Check name != "self"

     b. Check type exists

     c. Check for duplicate branch types:
        - If B.type in seenTypes:
          - Error: "Duplicate branch type"
        - Add B.type to seenTypes

     d. Create branch scope:
        - branchScope = new Scope(currentScope)
        - varSymbol = new VariableSymbol(B.name)
        - varSymbol.setType(B.type)
        - branchScope.add(varSymbol)

     e. Type-check branch expression:
        - branchType = typeCheck(B.expr) in branchScope
        - Add branchType to branchTypes

3. Compute result type:
   - Return leastUpperBound(branchTypes[0], branchTypes[1], ...)
```

---

## SELF_TYPE Implementation

SELF_TYPE is a special type representing "the type of the current object".

### Representation

```java
public class SelfType extends TypeSymbol {
    public SelfType() {
        super("SELF_TYPE");
    }
}
```

SELF_TYPE is a singleton added to global scope during initialization.

### Scope Rules

**`self` has type SELF_TYPE** in all contexts:

```cool
class A {
    x : Int;
    f() : SELF_TYPE {
        self  -- Type: SELF_TYPE, not A
    };
};
```

### Assignment Compatibility

```
ALGORITHM: isSelfTypeCompatible(child, parent)
─────────────────────────────────────────────────────────────
1. If parent is SELF_TYPE and child is SELF_TYPE:
   - Return true  -- SELF_TYPE = SELF_TYPE

2. If parent is SELF_TYPE and child is not SELF_TYPE:
   - Return false  -- Cannot assign concrete type to SELF_TYPE

3. If parent is not SELF_TYPE:
   a. If child is SELF_TYPE:
      - Return currentClass.isSubclassOf(parent)
      -- SELF_TYPE(C) can be assigned to T if C ≤ T

   b. If child is not SELF_TYPE:
      - Return child.isSubclassOf(parent)
      -- Regular subtype check
```

**Examples**:
```cool
class A {
    x : SELF_TYPE;
    y : A;

    f() : Int {
        {
            x <- self;          -- OK: SELF_TYPE = SELF_TYPE
            x <- new A;         -- ERROR: A ≠ SELF_TYPE
            x <- new SELF_TYPE; -- OK: SELF_TYPE = SELF_TYPE

            y <- self;          -- OK: SELF_TYPE(A) ≤ A
            y <- new A;         -- OK: A ≤ A
            y <- new SELF_TYPE; -- OK: SELF_TYPE(A) ≤ A

            0;
        }
    };
};
```

### Method Return Type Resolution

When a method returns SELF_TYPE, the result type depends on the receiver:

```
Rule 1: For explicit dispatch expr.method()
  If method returns SELF_TYPE:
    - If expr has type SELF_TYPE → result is SELF_TYPE
    - If expr has type T → result is T

Rule 2: For implicit dispatch method()
  If method returns SELF_TYPE:
    - Result is SELF_TYPE (receiver is self)

Rule 3: For static dispatch expr@T.method()
  If method returns SELF_TYPE:
    - If expr has type SELF_TYPE → result is SELF_TYPE
    - If expr has type C → result is C
  Note: The dispatch class T does NOT affect the result
```

**Example**:
```cool
class A {
    f() : SELF_TYPE { self };
};

class B inherits A {
    g() : Int { 0 };
};

class C {
    test() : Int {
        let a : A <- new B in
            a.f().g()  -- Type of a.f() is A (not B!)
                       -- ERROR: g() undefined in A
    };
};
```

### SELF_TYPE in If Expressions

```cool
class A {
    x : SELF_TYPE;

    f() : Int {
        {
            x <- if true then self else x fi;
            -- Both branches: SELF_TYPE → result: SELF_TYPE
            -- OK: SELF_TYPE = SELF_TYPE

            x <- if true then self else new A fi;
            -- then: SELF_TYPE, else: A
            -- LUB(SELF_TYPE(A), A) = A
            -- ERROR: A ≠ SELF_TYPE

            0;
        }
    };
};
```

### SELF_TYPE Restrictions

SELF_TYPE **cannot** be used in:

1. **Formal parameters**:
```cool
f(x : SELF_TYPE) : Int { 0 };  -- ERROR
```

2. **Static dispatch**:
```cool
expr@SELF_TYPE.method()  -- ERROR
```

3. **Arithmetic operations**:
```cool
let x : SELF_TYPE in x + 1  -- ERROR
```

---

## Error Handling

### Error Recovery with ErrorType

`ErrorType` is a special type used to suppress cascading errors:

```java
public class ErrorType extends ClassSymbol {
    public ErrorType() {
        super("$ErrorType");
    }
}
```

**Strategy**: When an undefined type/identifier is encountered, return ErrorType instead of a real type. Subsequent type checks involving ErrorType skip error reporting.

**Example**:
```cool
class A {
    f(x : B) : C {  -- B undefined, C undefined
        x.method()
    };
};

Errors reported:
1. "formal parameter x with undefined type B"
2. "method f with undefined return type C"

Errors NOT reported (cascading):
- "Undefined method in ErrorType" (because x has ErrorType)
- "Type ErrorType incompatible" (because return type is ErrorType)
```

### Error Checking Pattern

```java
if (exprType != null && varType != null) {
    // Skip check if either is ErrorType
    if (!(exprType instanceof ErrorType) && !(varType instanceof ErrorType)) {
        if (!isSelfTypeCompatible(exprType, varType)) {
            reportError(...);
        }
    }
}
```

### Compilation Flow

```
Pass 1 → [Errors?] → STOP, report "Compilation halted"
       ↓ No errors
Pass 2 → Continue
       ↓
Pass 3 → Continue even if Pass 2 had errors
       ↓
[Any errors?] → Report "Compilation halted"
```

**Rationale**: Running Pass 3 even after Pass 2 errors allows finding all semantic errors in one run, improving the developer experience.

---

## Key Algorithms

### Least Upper Bound (LUB)

Computes the nearest common ancestor in the inheritance tree:

```
ALGORITHM: leastUpperBound(A, B)
─────────────────────────────────────────────────────────────
INPUT:  A, B - ClassSymbols
OUTPUT: Nearest common ancestor in inheritance tree

1. If A == B:
   - Return A

2. Build ancestor chain for A:
   - ancestorsA = []
   - current = A
   - While current != null:
     - Add current to ancestorsA
     - current = current.parent

3. Find first common ancestor:
   - current = B
   - While current != null:
     - If current in ancestorsA:
       - Return current
     - current = current.parent

4. Return Object (should never reach here if trees rooted at Object)
```

**Example**:
```
Inheritance tree:
    Object
      / \
     A   B
      \ /
       C

LUB(C, C) = C
LUB(A, B) = Object
LUB(C, A) = A
LUB(C, B) = B
```

**Visual Algorithm**:
```
     Object
     /    \
    A      B
   / \    / \
  C   D  E   F

ancestorsA(C) = [C, A, Object]
ancestorsA(D) = [D, A, Object]

LUB(C, D):
  current = D
  D not in [C, A, Object]
  current = A
  A in [C, A, Object] → Return A
```

### Subtype Checking

```
ALGORITHM: isSubtype(child, parent)
─────────────────────────────────────────────────────────────
INPUT:  child, parent - TypeSymbols
OUTPUT: true if child ≤ parent

1. If child is ErrorType or parent is ErrorType:
   - Return true (skip check for error recovery)

2. If child is SELF_TYPE:
   - child = currentClass

3. If parent is SELF_TYPE:
   - Return false (only SELF_TYPE ≤ SELF_TYPE, handled separately)

4. Return child.isSubclassOf(parent)

─────────────────────────────────────────────────────────────
ALGORITHM: isSubclassOf(C, T)
─────────────────────────────────────────────────────────────
Walk up inheritance chain from C:
  current = C
  While current != null:
    If current == T:
      Return true
    current = current.parent
  Return false
```

### Method Lookup

```
ALGORITHM: lookupMethod(className, methodName)
─────────────────────────────────────────────────────────────
Search current class and parent chain:

  current = this  (current class)
  While current != null:
    If current.methods.contains(methodName):
      Return current.methods.get(methodName)
    current = current.parent

  Return null  (not found)
```

**Note**: Methods defined in derived classes override parent methods due to search order.

### Attribute Lookup

```
ALGORITHM: lookupAttribute(attributeName)
─────────────────────────────────────────────────────────────
Similar to method lookup, but searches attribute scopes:

  current = this
  While current != null:
    attr = current.attributeScope.lookup(attributeName)
    If attr != null:
      Return attr
    current = current.parent

  Return null
```

---

## Grammar Precedence Fix

### The Problem

Original grammar had assignment at highest precedence:
```antlr
expr
    : name=ID ASSIGN e=expr    # assign
    | expr DOT method(...)      # explicitDispatch
    ...
```

This caused `c <- b.f()` to parse as `(c <- b).f()` instead of `c <- (b.f())`.

### The Solution

Move assignment to **lowest precedence** (before id):
```antlr
expr
    : expr DOT method(...)      # explicitDispatch
    | ...
    | name=ID ASSIGN e=expr     # assign  ← moved down
    | name=ID                   # id
    ...
```

Now `b.f()` is parsed as a complete expression before being used as the RHS of assignment.

---

## Testing Strategy

The test suite validates:

1. **Tests 01-05**: Symbol definition (classes, attributes, methods, let, case)
2. **Test 06**: Identifier resolution
3. **Tests 07-17**: Type checking (arithmetic, relational, assignment, dispatch, control flow)
4. **Test 18**: Method dispatch with static typing
5. **Test 19**: SELF_TYPE semantics
6. **Test 20**: Built-in classes (Object, IO, String)

All 20 tests must pass with exact error message matching for 100/100 score.

---

## Summary

This implementation demonstrates:
- **Multi-pass semantic analysis** to handle forward references
- **Visitor pattern** for AST traversal
- **Symbol tables with scoping** for name resolution
- **Type hierarchy** with inheritance and subtyping
- **SELF_TYPE** implementation following Cool semantics
- **Error recovery** to report multiple errors per compilation
- **Comprehensive type checking** for all Cool constructs

The result is a complete semantic analyzer that validates Cool programs and produces detailed, helpful error messages.
