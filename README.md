# COOL Compiler

A full-featured compiler for the COOL (Classroom Object-Oriented Language) programming language, implementing lexical analysis, parsing, semantic analysis, and MIPS assembly code generation.

## Table of Contents

- [Overview](#overview)
- [Features](#features)
- [Architecture](#architecture)
- [Installation](#installation)
- [Building the Compiler](#building-the-compiler)
- [Usage](#usage)
- [Testing](#testing)
- [Project Structure](#project-structure)
- [Technology Stack](#technology-stack)
- [Documentation](#documentation)
- [Examples](#examples)
- [Contributing](#contributing)

## Overview

COOL (Classroom Object-Oriented Language) is a statically-typed, object-oriented programming language designed for educational purposes. This compiler translates COOL source code into executable MIPS assembly code.

### What is COOL?

COOL demonstrates fundamental compiler concepts including:

- **Object-Oriented Programming**: Classes, inheritance, method dispatch
- **Static Type System**: Type checking with polymorphic SELF_TYPE
- **Modern Language Features**: Automatic memory management, first-class functions
- **Control Flow**: If/else, while loops, pattern matching (case expressions)
- **Expression-Based**: Everything is an expression with a type and value

### Compilation Pipeline

```
Source Code (.cl)
    ↓
Lexical Analysis (Tokenization)
    ↓
Syntactic Analysis (AST Generation)
    ↓
Semantic Analysis (Type Checking)
    ↓
Code Generation (MIPS Assembly)
    ↓
Executable (.s)
```

## Features

### Language Support

- ✅ **Classes and Inheritance**: Single inheritance with Object as root
- ✅ **Type System**: Static typing with SELF_TYPE for polymorphic returns
- ✅ **Method Dispatch**: Dynamic, static (@Type), and implicit dispatch
- ✅ **Pattern Matching**: Case expressions with type-based branching
- ✅ **Let Bindings**: Local variable declarations with initialization
- ✅ **Control Flow**: If/else conditionals, while loops
- ✅ **Operators**: Arithmetic, comparison, logical, and assignment
- ✅ **Built-in Classes**: Object, IO, String, Int, Bool

### Compiler Features

- ✅ **Multi-file Compilation**: Compile multiple .cl files together
- ✅ **Three-Pass Semantic Analysis**:
  - Pass 1: Class hierarchy validation and cycle detection
  - Pass 2: Symbol definition (attributes and methods)
  - Pass 3: Comprehensive type checking
- ✅ **Error Recovery**: Reports multiple errors with detailed messages
- ✅ **Code Optimization**: Efficient MIPS code generation with register allocation
- ✅ **Symbol Table Management**: Scoped symbol resolution with inheritance

## Architecture

### Compiler Phases

#### 1. Lexical Analysis
- **Input**: COOL source files (`.cl`)
- **Process**: Tokenization using ANTLR4 lexer
- **Output**: Token stream
- **Implementation**: `CoolLexer.g4`

#### 2. Syntactic Analysis
- **Input**: Token stream
- **Process**: Parsing with ANTLR4 parser
- **Output**: Abstract Syntax Tree (AST)
- **Implementation**: `CoolParser.g4`

#### 3. Semantic Analysis
- **Input**: AST
- **Process**: Three-pass validation and type checking
- **Output**: Annotated AST with type information
- **Implementation**: 
  - `ResolutionPassesVisitor.java` (Pass 1 & 2)
  - `TypeCheckingVisitor.java` (Pass 3)

#### 4. Code Generation
- **Input**: Validated AST
- **Process**: MIPS assembly code generation
- **Output**: MIPS assembly (`.s`)
- **Implementation**: `CodeGenVisitor.java`

### Key Design Patterns

- **Visitor Pattern**: AST traversal for semantic analysis and code generation
- **Symbol Table**: Hierarchical scoping with inheritance chain lookup
- **Error Recovery**: ErrorType propagation to avoid cascading errors
- **Three-Pass Architecture**: Handles forward references and complex dependencies

## Installation

### Prerequisites

- **Java**: OpenJDK 21 or later
- **ANTLR**: 4.13.0 (included as `antlr-4.13.0-complete.jar`)
- **SPIM**: MIPS simulator for running generated code
- **Docker** (optional): For containerized builds and testing

### System Dependencies

```bash
# Ubuntu/Debian
sudo apt-get update
sudo apt-get install -y openjdk-21-jdk spim

# macOS
brew install openjdk@21 spim
```

## Building the Compiler

### Using Make

```bash
# Navigate to the checker directory
cd checker

# Generate lexer and parser from ANTLR grammars
make build

# Compile the compiler
make compiler

# Clean build artifacts
make clean
```

### Manual Build

```bash
# Generate lexer
java -jar antlr-4.13.0-complete.jar src/cool/lexer/CoolLexer.g4

# Generate parser
java -jar antlr-4.13.0-complete.jar -lib src/cool/lexer -listener -visitor src/cool/parser/CoolParser.g4

# Compile all Java files
javac -cp .:antlr-4.13.0-complete.jar src/cool/compiler/*.java src/cool/structures/*.java

# Run the compiler
java -cp .:antlr-4.13.0-complete.jar cool.compiler.Compiler <input.cl> > output.s
```

### Using Docker

```bash
# Build Docker image
./local.sh docker build

# Run tests in container
./local.sh checker
```

## Usage

### Basic Compilation

```bash
# Compile a single COOL file
java -cp .:antlr-4.13.0-complete.jar cool.compiler.Compiler program.cl > program.s

# Compile multiple files
java -cp .:antlr-4.13.0-complete.jar cool.compiler.Compiler file1.cl file2.cl file3.cl > output.s
```

### Running Generated Code

```bash
# Execute with SPIM simulator
spim -exception_file trap.handler.nogc -file program.s
```

### Example Workflow

```bash
# 1. Write a COOL program
cat > hello.cl << 'EOF'
class Main inherits IO {
    main() : Object {
        out_string("Hello, World!\n")
    };
};
EOF

# 2. Compile to MIPS assembly
java -cp .:antlr-4.13.0-complete.jar cool.compiler.Compiler hello.cl > hello.s

# 3. Run with SPIM
spim -exception_file trap.handler.nogc -file hello.s
```

## Testing

### Automated Test Suite

The compiler includes 32 comprehensive test cases covering all language features.

```bash
# Run all tests
cd checker
./checker.sh

# Run with Docker
./local.sh checker --force_build
```

### Test Categories

- **Tests 01-05**: Symbol definition and scope resolution
- **Test 06**: Identifier resolution
- **Tests 07-17**: Type checking (arithmetic, dispatch, control flow)
- **Test 18**: Static method dispatch
- **Test 19**: SELF_TYPE semantics
- **Test 20**: Built-in class functionality
- **Tests 21-32**: Code generation and runtime behavior

### Test Output

```
Running test 01_symbol_table.............................................OK
Running test 02_class_hierarchy..........................................OK
Running test 03_type_checking............................................OK
...
Total: 32/32 (100%)
```

## Project Structure

```
COOLcompiler/
├── src/
│   └── cool/
│       ├── compiler/
│       │   ├── Compiler.java              # Main entry point
│       │   ├── ResolutionPassesVisitor.java   # Pass 1 & 2: Symbol resolution
│       │   ├── TypeCheckingVisitor.java   # Pass 3: Type checking
│       │   └── CodeGenVisitor.java        # MIPS code generation
│       ├── lexer/
│       │   └── CoolLexer.g4               # Lexical grammar (ANTLR)
│       ├── parser/
│       │   └── CoolParser.g4              # Syntactic grammar (ANTLR)
│       └── structures/
│           ├── SymbolTable.java           # Global symbol management
│           ├── Scope.java                 # Scoped symbol resolution
│           ├── ClassSymbol.java           # Class representation
│           ├── MethodSymbol.java          # Method signatures
│           ├── TypeSymbol.java            # Type hierarchy
│           ├── AttributeSymbol.java       # Class attributes
│           ├── VariableSymbol.java        # Local variables
│           ├── FormalSymbol.java          # Method parameters
│           ├── SelfType.java              # SELF_TYPE implementation
│           └── ErrorType.java             # Error recovery
├── checker/
│   ├── tests/                             # 32 test cases with expected outputs
│   ├── Makefile                           # Build automation
│   ├── checker.sh                         # Test runner
│   └── trap.handler.nogc                  # SPIM trap handler
├── antlr-4.13.0-complete.jar              # ANTLR runtime
├── Dockerfile                             # Container configuration
├── local.sh                               # Docker build/test script
├── SEMANTIC_ANALYSIS.md                   # Detailed semantic analysis documentation
└── SYNTACTIC_AND_CODE_GEN.md              # Parsing and code generation documentation
```

## Technology Stack

| Component | Technology | Purpose |
|-----------|-----------|---------|
| **Parser Generator** | ANTLR 4.13.0 | Grammar-based lexical and syntactic analysis |
| **Language** | Java (OpenJDK 21) | Compiler implementation |
| **Target Architecture** | MIPS Assembly | Generated code format |
| **Simulator** | SPIM | MIPS code execution |
| **Build System** | Make | Build automation |
| **Containerization** | Docker | Reproducible builds and testing |
| **Version Control** | Git | Source code management |

## Documentation

### Comprehensive Guides

- **[SEMANTIC_ANALYSIS.md](SEMANTIC_ANALYSIS.md)**: Deep dive into the three-pass semantic analysis
  - Class hierarchy validation and cycle detection
  - Symbol definition and override checking
  - Type checking algorithms and SELF_TYPE implementation
  - Error recovery strategies
  - Key algorithms (LUB, subtype checking, method lookup)

- **[SYNTACTIC_AND_CODE_GEN.md](SYNTACTIC_AND_CODE_GEN.md)**: Parsing and code generation details
  - ANTLR grammar specifications
  - Expression precedence handling
  - MIPS code generation patterns
  - Memory layout and runtime organization
  - Method dispatch mechanisms
  - Control flow translation

### Quick Reference

#### COOL Language Syntax

**Class Definition:**
```cool
class ClassName inherits ParentClass {
    attribute : Type;
    
    method(param : Type) : ReturnType {
        expression
    };
};
```

**Expressions:**
```cool
-- Assignment
variable <- expression

-- Method dispatch
object.method(args)
object@Type.method(args)  -- static dispatch

-- Control flow
if condition then expr1 else expr2 fi
while condition loop expr pool

-- Pattern matching
case expr of
    x : Type1 => expr1;
    y : Type2 => expr2;
esac

-- Let binding
let x : Type <- init in body

-- Arithmetic and comparison
a + b, a - b, a * b, a / b
a < b, a <= b, a = b

-- Logical
not expr, isvoid expr

-- Object creation
new ClassName
```

## Examples

### Hello World

```cool
class Main inherits IO {
    main() : Object {
        out_string("Hello, World!\n")
    };
};
```

### Factorial

```cool
class Main inherits IO {
    main() : Object {
        let x : Int <- 5 in
            out_int(factorial(x))
    };
    
    factorial(n : Int) : Int {
        if n = 0 then 1
        else n * factorial(n - 1)
        fi
    };
};
```

### Inheritance and Polymorphism

```cool
class Shape {
    area() : Int { 0 };
};

class Rectangle inherits Shape {
    width : Int;
    height : Int;
    
    init(w : Int, h : Int) : SELF_TYPE {
        {
            width <- w;
            height <- h;
            self;
        }
    };
    
    area() : Int {
        width * height
    };
};

class Main inherits IO {
    main() : Object {
        let r : Shape <- (new Rectangle).init(5, 3) in
            out_int(r.area())  -- Prints 15
    };
};
```

### Pattern Matching

```cool
class Main inherits IO {
    process(obj : Object) : Object {
        case obj of
            x : Int => out_string("Integer\n");
            s : String => out_string("String\n");
            o : Object => out_string("Other\n");
        esac
    };
    
    main() : Object {
        {
            process(5);
            process("hello");
            process(new Object);
        }
    };
};
```

## Contributing

This project was developed as part of a compilers course. Contributions are welcome for:

- Bug fixes and improvements
- Additional test cases
- Performance optimizations
- Documentation enhancements
- Code generation improvements

### Development Workflow

1. Fork the repository
2. Create a feature branch: `git checkout -b feature-name`
3. Make your changes
4. Run tests: `cd checker && ./checker.sh`
5. Commit with descriptive messages
6. Push to your fork
7. Create a pull request

### Code Style

- Follow existing Java conventions
- Add comments for complex algorithms
- Update documentation for new features
- Ensure all tests pass before submitting

## License

This project is part of an academic course on compiler design. Please refer to your institution's academic integrity policies when using this code.

## Acknowledgments

- **COOL Language**: Designed by Alex Aiken at Stanford University
- **ANTLR**: Powerful parser generator by Terence Parr
- **Course**: Compilers course curriculum and test suite

---

**Built with ❤️ for learning compiler design**
