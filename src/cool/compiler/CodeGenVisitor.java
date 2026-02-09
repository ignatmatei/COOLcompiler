package cool.compiler;

import cool.parser.CoolParser;
import cool.parser.CoolParserBaseVisitor;
import cool.structures.*;

import java.util.*;

public class CodeGenVisitor extends CoolParserBaseVisitor<String> {
    private ClassSymbol currentClass;
    private Scope currentScope;
    private MethodSymbol currentMethod;
    private String currentFileName;

    // Maps for tracking constants
    private Map<Integer, String> intConstants = new LinkedHashMap<>();
    private Map<String, String> stringConstants = new LinkedHashMap<>();
    private Map<Boolean, String> boolConstants = new LinkedHashMap<>();

    // Class information
    private List<ClassSymbol> allClasses = new ArrayList<>();
    private Map<String, Integer> classTags = new LinkedHashMap<>();
    private Map<String, Integer> classMinTags = new LinkedHashMap<>();
    private Map<String, Integer> classMaxTags = new LinkedHashMap<>();
    private Map<String, List<AttributeSymbol>> classAttributes = new LinkedHashMap<>();

    // Code accumulation
    private StringBuilder dataSection = new StringBuilder();
    private StringBuilder textSection = new StringBuilder();

    // Variable tracking
    private Map<String, Integer> localOffsets = new HashMap<>();
    private int currentLocalOffset;
    private int labelCounter = 0;

    // Basic class symbols
    private ClassSymbol objectClass;
    private ClassSymbol ioClass;
    private ClassSymbol intClass;
    private ClassSymbol stringClass;
    private ClassSymbol boolClass;

    public String generate(CoolParser.ProgramContext ctx) {
        // Get basic classes
        objectClass = (ClassSymbol) SymbolTable.globals.lookup("Object");
        ioClass = (ClassSymbol) SymbolTable.globals.lookup("IO");
        intClass = (ClassSymbol) SymbolTable.globals.lookup("Int");
        stringClass = (ClassSymbol) SymbolTable.globals.lookup("String");
        boolClass = (ClassSymbol) SymbolTable.globals.lookup("Bool");

        // Collect all classes in inheritance order
        collectClasses(ctx);

        // Assign class tags
        assignClassTags();

        // Compute attribute and method offsets for all classes
        computeOffsets();

        // Pre-populate default constants to ensure they get correct labels
        intConstants.put(0, "int_const0");
        stringConstants.put("", "str_const0");
        boolConstants.put(false, "bool_const0");
        boolConstants.put(true, "bool_const1");

        // Pre-collect all filenames as string constants
        for (var classDefCtx : ctx.classDefine()) {
            String fileName = Compiler.fileNames.get(classDefCtx);
            if (fileName != null) {
                String shortName = new java.io.File(fileName).getName();
                getStringConstant(shortName);
            }
        }

        // Generate code
        generateDataSection(ctx);
        generateTextSection(ctx);

        return dataSection.toString() + textSection.toString();
    }

    private void collectClasses(CoolParser.ProgramContext ctx) {
        // Add basic classes first in order
        allClasses.add(objectClass);
        allClasses.add(ioClass);
        allClasses.add(intClass);
        allClasses.add(stringClass);
        allClasses.add(boolClass);

        // Initialize empty attribute lists for basic classes
        classAttributes.put("Object", new ArrayList<>());
        classAttributes.put("IO", new ArrayList<>());
        classAttributes.put("Int", new ArrayList<>());
        classAttributes.put("String", new ArrayList<>());
        classAttributes.put("Bool", new ArrayList<>());

        // Collect user-defined classes and their attributes
        List<ClassSymbol> userClasses = new ArrayList<>();
        for (var classDefCtx : ctx.classDefine()) {
            String className = classDefCtx.type.getText();
            ClassSymbol classSymbol = (ClassSymbol) SymbolTable.globals.lookup(className);
            if (classSymbol != null) {
                userClasses.add(classSymbol);

                // Collect attributes for this class
                List<AttributeSymbol> attrs = new ArrayList<>();
                for (var feature : classDefCtx.feature()) {
                    if (feature instanceof CoolParser.AttributeContext) {
                        CoolParser.AttributeContext attrCtx = (CoolParser.AttributeContext) feature;
                        String attrName = attrCtx.name.getText();
                        AttributeSymbol attrSym = (AttributeSymbol) classSymbol.lookupAttribute(attrName);
                        if (attrSym != null) {
                            attrs.add(attrSym);
                        }
                    }
                }
                classAttributes.put(className, attrs);
            }
        }

        // Sort user classes in depth-first order
        Set<ClassSymbol> visited = new HashSet<>();
        for (ClassSymbol cls : userClasses) {
            if (!visited.contains(cls)) {
                dfsClass(cls, visited, allClasses);
            }
        }
    }

    private void dfsClass(ClassSymbol cls, Set<ClassSymbol> visited, List<ClassSymbol> result) {
        visited.add(cls);

        // Visit children first (classes that inherit from this one)
        for (ClassSymbol other : getAllUserClasses()) {
            if (!visited.contains(other) && other.getParent() == cls) {
                dfsClass(other, visited, result);
            }
        }

        result.add(cls);
    }

    private List<ClassSymbol> getAllUserClasses() {
        List<ClassSymbol> userClasses = new ArrayList<>();
        for (ClassSymbol cls : allClasses) {
            if (cls != objectClass && cls != ioClass && cls != intClass &&
                cls != stringClass && cls != boolClass) {
                userClasses.add(cls);
            }
        }
        return userClasses;
    }

    private void assignClassTags() {
        // Assign tags in the order classes appear in allClasses
        for (int i = 0; i < allClasses.size(); i++) {
            ClassSymbol cls = allClasses.get(i);
            classTags.put(cls.getName(), i);
        }

        // Compute min/max tags for case statement
        for (ClassSymbol cls : allClasses) {
            int minTag = classTags.get(cls.getName());
            int maxTag = minTag;

            // Find all subclasses
            for (ClassSymbol other : allClasses) {
                if (other != cls && other.isSubclassOf(cls)) {
                    int tag = classTags.get(other.getName());
                    minTag = Math.min(minTag, tag);
                    maxTag = Math.max(maxTag, tag);
                }
            }

            classMinTags.put(cls.getName(), minTag);
            classMaxTags.put(cls.getName(), maxTag);
        }
    }

    private void computeOffsets() {
        for (ClassSymbol cls : allClasses) {
            // Build complete attribute list including inherited ones
            List<AttributeSymbol> allAttrs = new ArrayList<>();

            // Collect attributes from parent classes first
            List<ClassSymbol> hierarchy = new ArrayList<>();
            ClassSymbol current = cls;
            while (current != null) {
                hierarchy.add(0, current);
                current = current.getParent();
            }

            // Add attributes in order from base to derived
            for (ClassSymbol c : hierarchy) {
                List<AttributeSymbol> classAttrs = classAttributes.get(c.getName());
                if (classAttrs != null) {
                    allAttrs.addAll(classAttrs);
                }
            }

            // Compute attribute offsets (starting from 12, after header)
            for (int i = 0; i < allAttrs.size(); i++) {
                allAttrs.get(i).setOffset(12 + i * 4);
            }

            // Compute method offsets in dispatch table
            List<MethodSymbol> methods = getAllMethods(cls);
            for (int i = 0; i < methods.size(); i++) {
                methods.get(i).setOffset(i * 4);
            }
        }
    }

    private List<AttributeSymbol> getAllAttributes(ClassSymbol cls) {
        List<AttributeSymbol> allAttrs = new ArrayList<>();

        // Build list from parent to child
        List<ClassSymbol> hierarchy = new ArrayList<>();
        ClassSymbol current = cls;
        while (current != null) {
            hierarchy.add(0, current);
            current = current.getParent();
        }

        // Collect attributes in order from base to derived
        for (ClassSymbol c : hierarchy) {
            List<AttributeSymbol> classAttrs = classAttributes.get(c.getName());
            if (classAttrs != null) {
                allAttrs.addAll(classAttrs);
            }
        }

        return allAttrs;
    }

    private List<MethodSymbol> getAllMethods(ClassSymbol cls) {
        List<MethodSymbol> methods = new ArrayList<>();
        Map<String, MethodSymbol> methodMap = new LinkedHashMap<>();

        // Collect from parent first
        if (cls.getParent() != null) {
            for (MethodSymbol m : getAllMethods(cls.getParent())) {
                methodMap.put(m.getName(), m);
            }
        }

        // Override with methods from this class
        for (MethodSymbol m : cls.getMethods().values()) {
            methodMap.put(m.getName(), m);
        }

        methods.addAll(methodMap.values());
        return methods;
    }

    private void generateDataSection(CoolParser.ProgramContext ctx) {
        dataSection.append("\t.data\n");
        dataSection.append("\t.align\t2\n");

        // Global declarations
        dataSection.append("\t.globl\tclass_nameTab\n");
        dataSection.append("\t.globl\tInt_protObj\n");
        dataSection.append("\t.globl\tString_protObj\n");
        dataSection.append("\t.globl\tbool_const0\n");
        dataSection.append("\t.globl\tbool_const1\n");
        dataSection.append("\t.globl\tMain_protObj\n");

        // Class tags
        dataSection.append("\t.globl\t_int_tag\n");
        dataSection.append("\t.globl\t_string_tag\n");
        dataSection.append("\t.globl\t_bool_tag\n");
        dataSection.append("_int_tag:\n");
        dataSection.append("\t.word\t").append(classTags.get("Int")).append("\n");
        dataSection.append("_string_tag:\n");
        dataSection.append("\t.word\t").append(classTags.get("String")).append("\n");
        dataSection.append("_bool_tag:\n");
        dataSection.append("\t.word\t").append(classTags.get("Bool")).append("\n");

        // Collect all literals by visiting the AST
        collectLiterals(ctx);

        // Generate string constants
        for (Map.Entry<String, String> entry : stringConstants.entrySet()) {
            generateStringConstant(entry.getValue(), entry.getKey());
        }

        // Generate int constants
        for (Map.Entry<Integer, String> entry : intConstants.entrySet()) {
            generateIntConstant(entry.getValue(), entry.getKey());
        }

        // Generate bool constants
        generateBoolConstant("bool_const0", false);
        generateBoolConstant("bool_const1", true);

        // Class name table
        dataSection.append("class_nameTab:\n");
        for (ClassSymbol cls : allClasses) {
            String strLabel = getStringConstant(cls.getName());
            dataSection.append("\t.word\t").append(strLabel).append("\n");
        }

        // Class object table
        dataSection.append("class_objTab:\n");
        for (ClassSymbol cls : allClasses) {
            dataSection.append("\t.word\t").append(cls.getName()).append("_protObj\n");
            dataSection.append("\t.word\t").append(cls.getName()).append("_init\n");
        }

        // Generate prototype objects
        for (ClassSymbol cls : allClasses) {
            generatePrototypeObject(cls);
        }

        // Generate dispatch tables
        for (ClassSymbol cls : allClasses) {
            generateDispatchTable(cls);
        }

        // Heap start marker
        dataSection.append("\t.globl\theap_start\n");
        dataSection.append("heap_start:\n");
        dataSection.append("\t.word\t0\n");
    }

    private void collectLiterals(CoolParser.ProgramContext ctx) {
        // Collect class names first
        for (ClassSymbol cls : allClasses) {
            getStringConstant(cls.getName());
        }

        // Visit all expressions to collect literals
        new CoolParserBaseVisitor<Void>() {
            @Override
            public Void visitInt(CoolParser.IntContext ctx) {
                int value = Integer.parseInt(ctx.INT().getText());
                getIntConstant(value);
                return null;
            }

            @Override
            public Void visitString(CoolParser.StringContext ctx) {
                String value = ctx.STRING().getText();
                // Remove quotes
                value = value.substring(1, value.length() - 1);
                // Process escape sequences
                value = processEscapeSequences(value);
                getStringConstant(value);
                return null;
            }

            @Override
            public Void visitProgram(CoolParser.ProgramContext ctx) {
                for (var classDef : ctx.classDefine()) {
                    visitClassDefine(classDef);
                }
                return null;
            }

            @Override
            public Void visitClassDefine(CoolParser.ClassDefineContext ctx) {
                for (var feature : ctx.feature()) {
                    visit(feature);
                }
                return null;
            }

            @Override
            public Void visitMethod(CoolParser.MethodContext ctx) {
                visit(ctx.body);
                return null;
            }

            @Override
            public Void visitAttribute(CoolParser.AttributeContext ctx) {
                if (ctx.init != null) {
                    visit(ctx.init);
                }
                return null;
            }
        }.visit(ctx);
    }

    private String processEscapeSequences(String str) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            if (c == '\\' && i + 1 < str.length()) {
                char next = str.charAt(i + 1);
                switch (next) {
                    case 'n':
                        result.append('\n');
                        i++;
                        break;
                    case 't':
                        result.append('\t');
                        i++;
                        break;
                    case 'b':
                        result.append('\b');
                        i++;
                        break;
                    case 'f':
                        result.append('\f');
                        i++;
                        break;
                    default:
                        result.append(next);
                        i++;
                        break;
                }
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    private String getIntConstant(int value) {
        if (!intConstants.containsKey(value)) {
            String label = "int_const" + intConstants.size();
            intConstants.put(value, label);
        }
        return intConstants.get(value);
    }

    private String getStringConstant(String value) {
        if (!stringConstants.containsKey(value)) {
            String label = "str_const" + stringConstants.size();
            stringConstants.put(value, label);
        }
        return stringConstants.get(value);
    }

    private void generateStringConstant(String label, String value) {
        dataSection.append(label).append(":\n");
        dataSection.append("\t.word\t").append(classTags.get("String")).append("\n");

        // Size: header (3 words) + length object (1 word) + string data
        int stringWords = (value.length() / 4) + 1;
        int size = 3 + 1 + stringWords;
        dataSection.append("\t.word\t").append(size).append("\n");
        dataSection.append("\t.word\tString_dispTab\n");

        // Length object
        String lengthLabel = getIntConstant(value.length());
        dataSection.append("\t.word\t").append(lengthLabel).append("\n");

        // String data
        dataSection.append("\t.asciiz\t\"");
        for (char c : value.toCharArray()) {
            if (c == '\n') dataSection.append("\\n");
            else if (c == '\t') dataSection.append("\\t");
            else if (c == '"') dataSection.append("\\\"");
            else if (c == '\\') dataSection.append("\\\\");
            else dataSection.append(c);
        }
        dataSection.append("\"\n");
        dataSection.append("\t.align\t2\n");
    }

    private void generateIntConstant(String label, int value) {
        dataSection.append(label).append(":\n");
        dataSection.append("\t.word\t").append(classTags.get("Int")).append("\n");
        dataSection.append("\t.word\t4\n");
        dataSection.append("\t.word\tInt_dispTab\n");
        dataSection.append("\t.word\t").append(value).append("\n");
    }

    private void generateBoolConstant(String label, boolean value) {
        dataSection.append(label).append(":\n");
        dataSection.append("\t.word\t").append(classTags.get("Bool")).append("\n");
        dataSection.append("\t.word\t4\n");
        dataSection.append("\t.word\tBool_dispTab\n");
        dataSection.append("\t.word\t").append(value ? 1 : 0).append("\n");
    }

    private void generatePrototypeObject(ClassSymbol cls) {
        dataSection.append(cls.getName()).append("_protObj:\n");

        // Tag
        dataSection.append("\t.word\t").append(classTags.get(cls.getName())).append("\n");

        // Size
        List<AttributeSymbol> attrs = getAllAttributes(cls);
        int size = 3 + attrs.size(); // header + attributes

        // Special cases for basic types
        if (cls == stringClass) {
            size = 5; // header + length + empty string
        } else if (cls == intClass || cls == boolClass) {
            size = 4; // header + value
        }

        dataSection.append("\t.word\t").append(size).append("\n");

        // Dispatch table pointer
        dataSection.append("\t.word\t").append(cls.getName()).append("_dispTab\n");

        // Attributes with default values
        if (cls == intClass || cls == boolClass) {
            dataSection.append("\t.word\t0\n");
        } else if (cls == stringClass) {
            dataSection.append("\t.word\tint_const0\n");
            dataSection.append("\t.asciiz\t\"\"\n");
            dataSection.append("\t.align\t2\n");
        } else {
            for (AttributeSymbol attr : attrs) {
                TypeSymbol type = attr.getType();
                if (type != null) {
                    if (type.getName().equals("Int")) {
                        dataSection.append("\t.word\tint_const0\n");
                    } else if (type.getName().equals("String")) {
                        dataSection.append("\t.word\tstr_const0\n");
                    } else if (type.getName().equals("Bool")) {
                        dataSection.append("\t.word\tbool_const0\n");
                    } else {
                        dataSection.append("\t.word\t0\n");
                    }
                } else {
                    dataSection.append("\t.word\t0\n");
                }
            }
        }
    }

    private void generateDispatchTable(ClassSymbol cls) {
        dataSection.append(cls.getName()).append("_dispTab:\n");

        List<MethodSymbol> methods = getAllMethods(cls);
        for (MethodSymbol method : methods) {
            String ownerClass = method.getOwnerClass().getName();
            dataSection.append("\t.word\t").append(ownerClass).append(".").append(method.getName()).append("\n");
        }
    }

    private void generateTextSection(CoolParser.ProgramContext ctx) {
        textSection.append("\t.text\n");

        // Global declarations
        for (ClassSymbol cls : allClasses) {
            textSection.append("\t.globl\t").append(cls.getName()).append("_init\n");
        }
        textSection.append("\t.globl\tMain.main\n");

        // Generate init routines for all classes
        for (ClassSymbol cls : allClasses) {
            generateInitRoutine(cls, ctx);
        }

        // Generate method implementations
        for (var classDefCtx : ctx.classDefine()) {
            String className = classDefCtx.type.getText();
            currentClass = (ClassSymbol) SymbolTable.globals.lookup(className);
            if (currentClass == null) continue;

            // Get filename for this class from Compiler.fileNames
            currentFileName = Compiler.fileNames.get(classDefCtx);
            if (currentFileName != null) {
                // Extract just the filename without path
                currentFileName = new java.io.File(currentFileName).getName();
            }

            for (var feature : classDefCtx.feature()) {
                if (feature instanceof CoolParser.MethodContext) {
                    CoolParser.MethodContext methodCtx = (CoolParser.MethodContext) feature;
                    generateMethod(methodCtx);
                }
            }
        }
    }

    private void generateInitRoutine(ClassSymbol cls, CoolParser.ProgramContext ctx) {
        textSection.append(cls.getName()).append("_init:\n");

        // Prologue
        textSection.append("\taddiu\t$sp $sp -12\n");
        textSection.append("\tsw\t$fp 12($sp)\n");
        textSection.append("\tsw\t$s0 8($sp)\n");
        textSection.append("\tsw\t$ra 4($sp)\n");
        textSection.append("\taddiu\t$fp $sp 4\n");
        textSection.append("\tmove\t$s0 $a0\n");

        // Call parent init
        if (cls.getParent() != null) {
            textSection.append("\tjal\t").append(cls.getParent().getName()).append("_init\n");
        }

        // Initialize attributes defined in this class
        if (!isBasicClass(cls)) {
            // Find class definition in AST
            for (var classDefCtx : ctx.classDefine()) {
                if (classDefCtx.type.getText().equals(cls.getName())) {
                    currentClass = cls;
                    currentScope = new DefaultScope(cls.getAttributeScope());
                    VariableSymbol selfSymbol = new VariableSymbol("self");
                    selfSymbol.setType(cls);
                    currentScope.add(selfSymbol);
                    localOffsets.clear();
                    currentLocalOffset = 0;

                    for (var feature : classDefCtx.feature()) {
                        if (feature instanceof CoolParser.AttributeContext) {
                            CoolParser.AttributeContext attrCtx = (CoolParser.AttributeContext) feature;
                            if (attrCtx.init != null) {
                                // Generate code for initialization expression
                                visit(attrCtx.init);

                                // Store result in attribute
                                AttributeSymbol attrSym = (AttributeSymbol) cls.lookupAttribute(attrCtx.name.getText());
                                if (attrSym != null) {
                                    textSection.append("\tsw\t$a0 ").append(attrSym.getOffset()).append("($s0)\n");
                                }
                            }
                        }
                    }
                    break;
                }
            }
        }

        // Epilogue
        textSection.append("\tmove\t$a0 $s0\n");
        textSection.append("\tlw\t$fp 12($sp)\n");
        textSection.append("\tlw\t$s0 8($sp)\n");
        textSection.append("\tlw\t$ra 4($sp)\n");
        textSection.append("\taddiu\t$sp $sp 12\n");
        textSection.append("\tjr\t$ra\n");
    }

    private boolean isBasicClass(ClassSymbol cls) {
        return cls == objectClass || cls == ioClass || cls == intClass ||
               cls == stringClass || cls == boolClass;
    }

    private void generateMethod(CoolParser.MethodContext ctx) {
        String methodName = ctx.name.getText();
        currentMethod = currentClass.getMethods().get(methodName);
        if (currentMethod == null) return;

        textSection.append(currentClass.getName()).append(".").append(methodName).append(":\n");

        // Prologue
        textSection.append("\taddiu\t$sp $sp -12\n");
        textSection.append("\tsw\t$fp 12($sp)\n");
        textSection.append("\tsw\t$s0 8($sp)\n");
        textSection.append("\tsw\t$ra 4($sp)\n");
        textSection.append("\taddiu\t$fp $sp 4\n");
        textSection.append("\tmove\t$s0 $a0\n");

        // Set up scope with formals and self
        currentScope = new DefaultScope(currentClass.getAttributeScope());
        VariableSymbol selfSymbol = new VariableSymbol("self");
        selfSymbol.setType(currentClass);
        currentScope.add(selfSymbol);

        // Add formals to scope with their stack offsets
        localOffsets.clear();
        currentLocalOffset = 0;
        List<FormalSymbol> formals = currentMethod.getFormals();
        for (int i = 0; i < formals.size(); i++) {
            FormalSymbol formal = formals.get(i);
            currentScope.add(formal);
            // Formals are at $fp + 12 + i*4 (first formal at 12, second at 16, etc.)
            localOffsets.put(formal.getName(), 12 + i * 4);
        }

        // Generate method body
        visit(ctx.body);

        // Epilogue
        textSection.append("\tlw\t$fp 12($sp)\n");
        textSection.append("\tlw\t$s0 8($sp)\n");
        textSection.append("\tlw\t$ra 4($sp)\n");
        textSection.append("\taddiu\t$sp $sp 12\n");

        // Pop formal parameters (callee pops in Cool calling convention)
        if (formals.size() > 0) {
            textSection.append("\taddiu\t$sp $sp ").append(formals.size() * 4).append("\n");
        }

        textSection.append("\tjr\t$ra\n");
    }

    // Expression code generation

    @Override
    public String visitInt(CoolParser.IntContext ctx) {
        int value = Integer.parseInt(ctx.INT().getText());
        String label = getIntConstant(value);
        textSection.append("\tla\t$a0 ").append(label).append("\n");
        return null;
    }

    @Override
    public String visitString(CoolParser.StringContext ctx) {
        String value = ctx.STRING().getText();
        value = value.substring(1, value.length() - 1);
        value = processEscapeSequences(value);
        String label = getStringConstant(value);
        textSection.append("\tla\t$a0 ").append(label).append("\n");
        return null;
    }

    @Override
    public String visitTrue(CoolParser.TrueContext ctx) {
        textSection.append("\tla\t$a0 bool_const1\n");
        return null;
    }

    @Override
    public String visitFalse(CoolParser.FalseContext ctx) {
        textSection.append("\tla\t$a0 bool_const0\n");
        return null;
    }

    @Override
    public String visitId(CoolParser.IdContext ctx) {
        String name = ctx.name.getText();

        if (name.equals("self")) {
            textSection.append("\tmove\t$a0 $s0\n");
            return null;
        }

        // Check if it's a local variable (formal or let variable)
        if (localOffsets.containsKey(name)) {
            int offset = localOffsets.get(name);
            textSection.append("\tlw\t$a0 ").append(offset).append("($fp)\n");
            return null;
        }

        // Otherwise it's an attribute
        Symbol sym = currentScope.lookup(name);
        if (sym instanceof AttributeSymbol) {
            AttributeSymbol attr = (AttributeSymbol) sym;
            textSection.append("\tlw\t$a0 ").append(attr.getOffset()).append("($s0)\n");
        }

        return null;
    }

    @Override
    public String visitAssign(CoolParser.AssignContext ctx) {
        String name = ctx.name.getText();

        // Evaluate expression
        visit(ctx.e);

        // Store result
        if (localOffsets.containsKey(name)) {
            int offset = localOffsets.get(name);
            textSection.append("\tsw\t$a0 ").append(offset).append("($fp)\n");
        } else {
            // It's an attribute
            Symbol sym = currentScope.lookup(name);
            if (sym instanceof AttributeSymbol) {
                AttributeSymbol attr = (AttributeSymbol) sym;
                textSection.append("\tsw\t$a0 ").append(attr.getOffset()).append("($s0)\n");
            }
        }

        return null;
    }

    @Override
    public String visitBlock(CoolParser.BlockContext ctx) {
        for (var expr : ctx.expr()) {
            visit(expr);
        }
        return null;
    }

    @Override
    public String visitPlus(CoolParser.PlusContext ctx) {
        visit(ctx.e1);
        textSection.append("\tsw\t$a0 0($sp)\n");
        textSection.append("\taddiu\t$sp $sp -4\n");

        visit(ctx.e2);

        textSection.append("\tjal\tObject.copy\n");
        textSection.append("\tlw\t$t1 4($sp)\n");
        textSection.append("\tlw\t$t1 12($t1)\n");
        textSection.append("\tlw\t$t2 12($a0)\n");
        textSection.append("\tadd\t$t1 $t1 $t2\n");
        textSection.append("\tsw\t$t1 12($a0)\n");
        textSection.append("\taddiu\t$sp $sp 4\n");

        return null;
    }

    @Override
    public String visitMinus(CoolParser.MinusContext ctx) {
        visit(ctx.e1);
        textSection.append("\tsw\t$a0 0($sp)\n");
        textSection.append("\taddiu\t$sp $sp -4\n");

        visit(ctx.e2);

        textSection.append("\tjal\tObject.copy\n");
        textSection.append("\tlw\t$t1 4($sp)\n");
        textSection.append("\tlw\t$t1 12($t1)\n");
        textSection.append("\tlw\t$t2 12($a0)\n");
        textSection.append("\tsub\t$t1 $t1 $t2\n");
        textSection.append("\tsw\t$t1 12($a0)\n");
        textSection.append("\taddiu\t$sp $sp 4\n");

        return null;
    }

    @Override
    public String visitMult(CoolParser.MultContext ctx) {
        visit(ctx.e1);
        textSection.append("\tsw\t$a0 0($sp)\n");
        textSection.append("\taddiu\t$sp $sp -4\n");

        visit(ctx.e2);

        textSection.append("\tjal\tObject.copy\n");
        textSection.append("\tlw\t$t1 4($sp)\n");
        textSection.append("\tlw\t$t1 12($t1)\n");
        textSection.append("\tlw\t$t2 12($a0)\n");
        textSection.append("\tmul\t$t1 $t1 $t2\n");
        textSection.append("\tsw\t$t1 12($a0)\n");
        textSection.append("\taddiu\t$sp $sp 4\n");

        return null;
    }

    @Override
    public String visitDiv(CoolParser.DivContext ctx) {
        visit(ctx.e1);
        textSection.append("\tsw\t$a0 0($sp)\n");
        textSection.append("\taddiu\t$sp $sp -4\n");

        visit(ctx.e2);

        textSection.append("\tjal\tObject.copy\n");
        textSection.append("\tlw\t$t1 4($sp)\n");
        textSection.append("\tlw\t$t1 12($t1)\n");
        textSection.append("\tlw\t$t2 12($a0)\n");
        textSection.append("\tdiv\t$t1 $t1 $t2\n");
        textSection.append("\tsw\t$t1 12($a0)\n");
        textSection.append("\taddiu\t$sp $sp 4\n");

        return null;
    }

    @Override
    public String visitLessThan(CoolParser.LessThanContext ctx) {
        visit(ctx.e1);
        textSection.append("\tsw\t$a0 0($sp)\n");
        textSection.append("\taddiu\t$sp $sp -4\n");

        visit(ctx.e2);

        textSection.append("\tlw\t$t1 4($sp)\n");
        textSection.append("\tlw\t$t1 12($t1)\n");
        textSection.append("\tlw\t$t2 12($a0)\n");
        textSection.append("\tla\t$a0 bool_const1\n");
        textSection.append("\tblt\t$t1 $t2 label").append(labelCounter).append("\n");
        textSection.append("\tla\t$a0 bool_const0\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;
        textSection.append("\taddiu\t$sp $sp 4\n");

        return null;
    }

    @Override
    public String visitLessEqual(CoolParser.LessEqualContext ctx) {
        visit(ctx.e1);
        textSection.append("\tsw\t$a0 0($sp)\n");
        textSection.append("\taddiu\t$sp $sp -4\n");

        visit(ctx.e2);

        textSection.append("\tlw\t$t1 4($sp)\n");
        textSection.append("\tlw\t$t1 12($t1)\n");
        textSection.append("\tlw\t$t2 12($a0)\n");
        textSection.append("\tla\t$a0 bool_const1\n");
        textSection.append("\tble\t$t1 $t2 label").append(labelCounter).append("\n");
        textSection.append("\tla\t$a0 bool_const0\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;
        textSection.append("\taddiu\t$sp $sp 4\n");

        return null;
    }

    @Override
    public String visitEqual(CoolParser.EqualContext ctx) {
        visit(ctx.e1);
        textSection.append("\tsw\t$a0 0($sp)\n");
        textSection.append("\taddiu\t$sp $sp -4\n");

        visit(ctx.e2);

        textSection.append("\tlw\t$t1 4($sp)\n");
        textSection.append("\tmove\t$t2 $a0\n");
        textSection.append("\tla\t$a0 bool_const1\n");
        textSection.append("\tbeq\t$t1 $t2 label").append(labelCounter).append("\n");
        textSection.append("\tla\t$a1 bool_const0\n");
        textSection.append("\tjal\tequality_test\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;
        textSection.append("\taddiu\t$sp $sp 4\n");

        return null;
    }

    @Override
    public String visitNot(CoolParser.NotContext ctx) {
        visit(ctx.e);
        textSection.append("\tlw\t$t1 12($a0)\n");
        textSection.append("\tla\t$a0 bool_const1\n");
        textSection.append("\tbeqz\t$t1 label").append(labelCounter).append("\n");
        textSection.append("\tla\t$a0 bool_const0\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;

        return null;
    }

    @Override
    public String visitNegate(CoolParser.NegateContext ctx) {
        visit(ctx.e);
        textSection.append("\tjal\tObject.copy\n");
        textSection.append("\tlw\t$t1 12($a0)\n");
        textSection.append("\tneg\t$t1 $t1\n");
        textSection.append("\tsw\t$t1 12($a0)\n");

        return null;
    }

    @Override
    public String visitIsvoid(CoolParser.IsvoidContext ctx) {
        visit(ctx.e);
        textSection.append("\tmove\t$t1 $a0\n");
        textSection.append("\tla\t$a0 bool_const1\n");
        textSection.append("\tbeqz\t$t1 label").append(labelCounter).append("\n");
        textSection.append("\tla\t$a0 bool_const0\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;

        return null;
    }

    @Override
    public String visitNew(CoolParser.NewContext ctx) {
        String typeName = ctx.type.getText();

        if (typeName.equals("SELF_TYPE")) {
            // Dynamic allocation based on self's type
            textSection.append("\tlw\t$t1 0($s0)\n");
            textSection.append("\tla\t$t2 class_objTab\n");
            textSection.append("\tsll\t$t1 $t1 3\n");
            textSection.append("\taddu\t$t2 $t2 $t1\n");
            textSection.append("\tsw\t$t2 0($sp)\n");
            textSection.append("\taddiu\t$sp $sp -4\n");
            textSection.append("\tlw\t$a0 0($t2)\n");
            textSection.append("\tjal\tObject.copy\n");
            textSection.append("\tlw\t$t2 4($sp)\n");
            textSection.append("\taddiu\t$sp $sp 4\n");
            textSection.append("\tlw\t$t2 4($t2)\n");
            textSection.append("\tjalr\t$t2\n");
        } else {
            textSection.append("\tla\t$a0 ").append(typeName).append("_protObj\n");
            textSection.append("\tjal\tObject.copy\n");
            textSection.append("\tjal\t").append(typeName).append("_init\n");
        }

        return null;
    }

    @Override
    public String visitIf(CoolParser.IfContext ctx) {
        int endLabel = labelCounter++;
        int elseLabel = labelCounter++;

        visit(ctx.cond);
        textSection.append("\tlw\t$t1 12($a0)\n");
        textSection.append("\tbeqz\t$t1 label").append(elseLabel).append("\n");

        visit(ctx.thenBranch);
        textSection.append("\tj\tlabel").append(endLabel).append("\n");

        textSection.append("label").append(elseLabel).append(":\n");
        visit(ctx.elseBranch);

        textSection.append("label").append(endLabel).append(":\n");

        return null;
    }

    @Override
    public String visitWhile(CoolParser.WhileContext ctx) {
        int loopLabel = labelCounter++;
        int endLabel = labelCounter++;

        textSection.append("label").append(loopLabel).append(":\n");
        visit(ctx.cond);
        textSection.append("\tlw\t$t1 12($a0)\n");
        textSection.append("\tbeqz\t$t1 label").append(endLabel).append("\n");

        visit(ctx.body);
        textSection.append("\tj\tlabel").append(loopLabel).append("\n");

        textSection.append("label").append(endLabel).append(":\n");
        textSection.append("\tli\t$a0 0\n");

        return null;
    }

    @Override
    public String visitLet(CoolParser.LetContext ctx) {
        Scope savedScope = currentScope;
        currentScope = new DefaultScope(currentScope);

        int savedOffset = currentLocalOffset;

        // Process let variables
        for (var letVar : ctx.letVariable()) {
            String varName = letVar.name.getText();

            // Allocate space on stack
            textSection.append("\taddiu\t$sp $sp -4\n");
            currentLocalOffset -= 4;
            localOffsets.put(varName, currentLocalOffset);

            if (letVar.init != null) {
                visit(letVar.init);
            } else {
                // Default initialization
                String typeName = letVar.type.getText();
                if (typeName.equals("Int")) {
                    textSection.append("\tla\t$a0 int_const0\n");
                } else if (typeName.equals("String")) {
                    textSection.append("\tla\t$a0 str_const0\n");
                } else if (typeName.equals("Bool")) {
                    textSection.append("\tla\t$a0 bool_const0\n");
                } else {
                    textSection.append("\tli\t$a0 0\n");
                }
            }

            textSection.append("\tsw\t$a0 ").append(currentLocalOffset).append("($fp)\n");

            // Add to scope
            VariableSymbol varSym = new VariableSymbol(varName);
            TypeSymbol type = (TypeSymbol) SymbolTable.globals.lookup(letVar.type.getText());
            varSym.setType(type);
            currentScope.add(varSym);
        }

        // Evaluate body
        visit(ctx.body);

        // Deallocate let variables
        int numVars = ctx.letVariable().size();
        textSection.append("\taddiu\t$sp $sp ").append(numVars * 4).append("\n");

        // Remove variables from offsets map
        for (var letVar : ctx.letVariable()) {
            localOffsets.remove(letVar.name.getText());
        }

        currentLocalOffset = savedOffset;
        currentScope = savedScope;

        return null;
    }

    @Override
    public String visitImplicitDispatch(CoolParser.ImplicitDispatchContext ctx) {
        String methodName = ctx.method.getText();

        // Evaluate arguments in reverse order and push on stack
        List<CoolParser.ExprContext> args = ctx.expr();
        for (int i = args.size() - 1; i >= 0; i--) {
            visit(args.get(i));
            textSection.append("\tsw\t$a0 0($sp)\n");
            textSection.append("\taddiu\t$sp $sp -4\n");
        }

        // self is the receiver
        textSection.append("\tmove\t$a0 $s0\n");

        // Check for void dispatch
        textSection.append("\tbnez\t$a0 label").append(labelCounter).append("\n");
        // Handle dispatch on void - call _dispatch_abort
        String filenameLabel = getStringConstant(currentFileName != null ? currentFileName : "");
        int lineNumber = ctx.start.getLine();
        textSection.append("\tla\t$a0 ").append(filenameLabel).append("\n");
        textSection.append("\tli\t$t1 ").append(lineNumber).append("\n");
        textSection.append("\tjal\t_dispatch_abort\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;

        // Dynamic dispatch - look up method in dispatch table
        MethodSymbol method = currentClass.lookupMethod(methodName);
        if (method != null) {
            int methodOffset = method.getOffset();
            textSection.append("\tlw\t$t1 8($a0)\n"); // Load dispatch table pointer
            textSection.append("\tlw\t$t1 ").append(methodOffset).append("($t1)\n"); // Load method pointer
            textSection.append("\tjalr\t$t1\n"); // Call method
        }

        // Note: Arguments are popped by the callee (Cool calling convention)

        return null;
    }

    @Override
    public String visitExplicitDispatch(CoolParser.ExplicitDispatchContext ctx) {
        String methodName = ctx.method.getText();

        // Evaluate arguments in reverse order and push on stack
        List<CoolParser.ExprContext> args = ctx.expr();
        for (int i = args.size() - 1; i >= 1; i--) {
            visit(args.get(i));
            textSection.append("\tsw\t$a0 0($sp)\n");
            textSection.append("\taddiu\t$sp $sp -4\n");
        }

        // Evaluate receiver
        visit(args.get(0));

        // Check for void
        textSection.append("\tbnez\t$a0 label").append(labelCounter).append("\n");
        // Handle dispatch on void - call _dispatch_abort
        String filenameLabel2 = getStringConstant(currentFileName != null ? currentFileName : "");
        int lineNumber2 = ctx.start.getLine();
        textSection.append("\tla\t$a0 ").append(filenameLabel2).append("\n");
        textSection.append("\tli\t$t1 ").append(lineNumber2).append("\n");
        textSection.append("\tjal\t_dispatch_abort\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;

        if (ctx.type != null) {
            // Static dispatch - use the specified static type's dispatch table directly
            String staticType = ctx.type.getText();
            ClassSymbol staticClass = (ClassSymbol) SymbolTable.globals.lookup(staticType);
            if (staticClass != null) {
                MethodSymbol method = staticClass.lookupMethod(methodName);
                if (method != null) {
                    int methodOffset = method.getOffset();
                    // For static dispatch, load the dispatch table address directly
                    textSection.append("\tla\t$t1 ").append(staticType).append("_dispTab\n"); // Load dispatch table address
                    textSection.append("\tlw\t$t1 ").append(methodOffset).append("($t1)\n"); // Load method pointer
                    textSection.append("\tjalr\t$t1\n"); // Call method
                }
            }
        } else {
            // Dynamic dispatch without static type - need to find method offset
            // Try to find the method in various classes
            MethodSymbol method = null;

            // Try String class methods
            method = stringClass.lookupMethod(methodName);
            if (method == null) {
                // Try IO class methods
                method = ioClass.lookupMethod(methodName);
            }
            if (method == null) {
                // Try Int class methods
                method = intClass.lookupMethod(methodName);
            }
            if (method == null) {
                // Try current class
                method = currentClass.lookupMethod(methodName);
            }
            if (method == null) {
                // Try Object class
                method = objectClass.lookupMethod(methodName);
            }
            if (method == null) {
                // Try all user-defined classes
                for (ClassSymbol cls : allClasses) {
                    method = cls.lookupMethod(methodName);
                    if (method != null) break;
                }
            }

            textSection.append("\tlw\t$t1 8($a0)\n"); // Load dispatch table pointer
            if (method != null) {
                int methodOffset = method.getOffset();
                textSection.append("\tlw\t$t1 ").append(methodOffset).append("($t1)\n");
            } else {
                // Fallback
                textSection.append("\tlw\t$t1 0($t1)\n");
            }
            textSection.append("\tjalr\t$t1\n");
        }

        // Note: Arguments are popped by the callee (Cool calling convention)

        return null;
    }

    @Override
    public String visitCase(CoolParser.CaseContext ctx) {
        // Evaluate case expression
        visit(ctx.cond);

        // Check for void
        textSection.append("\tbnez\t$a0 label").append(labelCounter).append("\n");
        // Handle case on void - call _case_abort2
        String filenameLabel3 = getStringConstant(currentFileName != null ? currentFileName : "");
        int lineNumber3 = ctx.start.getLine();
        textSection.append("\tla\t$a0 ").append(filenameLabel3).append("\n");
        textSection.append("\tli\t$t1 ").append(lineNumber3).append("\n");
        textSection.append("\tjal\t_case_abort2\n");
        textSection.append("label").append(labelCounter).append(":\n");
        labelCounter++;

        // Allocate space for case value and save it
        textSection.append("\taddiu\t$sp $sp -4\n");
        int caseValueOffset = currentLocalOffset - 4;
        currentLocalOffset -= 4;
        textSection.append("\tsw\t$a0 ").append(caseValueOffset).append("($fp)\n");

        int endLabel = labelCounter++;

        // Sort branches by specificity (most specific first)
        // More specific = smaller tag range = fewer descendants
        List<CoolParser.BranchContext> branches = new ArrayList<>(ctx.branch());
        branches.sort((b1, b2) -> {
            String type1 = b1.type.getText();
            String type2 = b2.type.getText();
            int range1 = classMaxTags.get(type1) - classMinTags.get(type1);
            int range2 = classMaxTags.get(type2) - classMinTags.get(type2);
            // Smaller range first (more specific)
            if (range1 != range2) {
                return Integer.compare(range1, range2);
            }
            // If same range, use min tag (arbitrary but deterministic)
            return Integer.compare(classMinTags.get(type1), classMinTags.get(type2));
        });

        for (int i = 0; i < branches.size(); i++) {
            CoolParser.BranchContext branch = branches.get(i);
            int nextLabel = labelCounter++;

            // Load case value tag
            textSection.append("\tlw\t$a0 ").append(caseValueOffset).append("($fp)\n");
            textSection.append("\tlw\t$t1 0($a0)\n");

            // Check if tag matches this branch type
            String branchType = branch.type.getText();
            ClassSymbol branchClass = (ClassSymbol) SymbolTable.globals.lookup(branchType);
            if (branchClass != null) {
                int minTag = classMinTags.get(branchType);
                int maxTag = classMaxTags.get(branchType);

                textSection.append("\tli\t$t2 ").append(minTag).append("\n");
                textSection.append("\tblt\t$t1 $t2 label").append(nextLabel).append("\n");
                textSection.append("\tli\t$t2 ").append(maxTag).append("\n");
                textSection.append("\tbgt\t$t1 $t2 label").append(nextLabel).append("\n");

                // Matched this branch
                // Load case value and save to branch variable
                textSection.append("\tlw\t$a0 ").append(caseValueOffset).append("($fp)\n");
                textSection.append("\tsw\t$a0 0($sp)\n");
                // Allocate space for branch variable
                textSection.append("\taddiu\t$sp $sp -4\n");

                // Add branch variable to scope
                Scope savedScope = currentScope;
                currentScope = new DefaultScope(currentScope);
                int savedOffset = currentLocalOffset;
                currentLocalOffset -= 4;
                localOffsets.put(branch.name.getText(), currentLocalOffset);

                VariableSymbol branchVar = new VariableSymbol(branch.name.getText());
                branchVar.setType(branchClass);
                currentScope.add(branchVar);

                // Generate branch body
                visit(branch.body);

                // Clean up
                textSection.append("\taddiu\t$sp $sp 4\n");
                localOffsets.remove(branch.name.getText());
                currentLocalOffset = savedOffset;
                currentScope = savedScope;

                textSection.append("\tj\tlabel").append(endLabel).append("\n");
            }

            textSection.append("label").append(nextLabel).append(":\n");
        }

        // No match - call _case_abort
        textSection.append("\tlw\t$a0 ").append(caseValueOffset).append("($fp)\n");
        textSection.append("\tjal\t_case_abort\n");

        textSection.append("label").append(endLabel).append(":\n");
        textSection.append("\taddiu\t$sp $sp 4\n");
        currentLocalOffset += 4; // Restore local offset

        return null;
    }

    @Override
    public String visitParen(CoolParser.ParenContext ctx) {
        return visit(ctx.e);
    }

    private String getUniqueLabel() {
        return "label" + (labelCounter++);
    }
}
