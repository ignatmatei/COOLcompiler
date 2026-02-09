package cool.compiler;

import org.antlr.v4.runtime.Token;
import cool.parser.CoolParser;
import cool.parser.CoolParserBaseVisitor;
import cool.structures.*;

import java.util.*;

public class ResolutionPassesVisitor extends CoolParserBaseVisitor<Void> {
    private Map<String, ClassSymbol> classes = new LinkedHashMap<>();
    private ClassSymbol currentClass;

    // Pass 1: Collect and validate class definitions
    public void pass1(CoolParser.ProgramContext ctx) {
        // First, collect all class definitions
        for (var classDefCtx : ctx.classDefine()) {
            String className = classDefCtx.type.getText();
            Token classToken = classDefCtx.type;

            // Check for SELF_TYPE
            if (className.equals("SELF_TYPE")) {
                SymbolTable.error(classDefCtx, classToken, "Class has illegal name SELF_TYPE");
                continue;
            }

            // Check for redefinition
            if (classes.containsKey(className) || SymbolTable.globals.lookup(className) != null) {
                SymbolTable.error(classDefCtx, classToken, "Class " + className + " is redefined");
                continue;
            }

            ClassSymbol classSymbol = new ClassSymbol(className);
            classes.put(className, classSymbol);
        }

        // Set up inheritance relationships
        for (var classDefCtx : ctx.classDefine()) {
            String className = classDefCtx.type.getText();
            ClassSymbol classSymbol = classes.get(className);

            if (classSymbol == null) {
                continue; // Already reported error
            }

            String parentName = classDefCtx.parent != null ? classDefCtx.parent.getText() : "Object";
            Token parentToken = classDefCtx.parent != null ? classDefCtx.parent : classDefCtx.type;

            // Check for illegal parents
            if (parentName.equals("Int") || parentName.equals("String") || parentName.equals("Bool") || parentName.equals("SELF_TYPE")) {
                SymbolTable.error(classDefCtx, parentToken, "Class " + className + " has illegal parent " + parentName);
                continue;
            }

            // Look up parent class
            Symbol parentSymbol = SymbolTable.globals.lookup(parentName);
            if (parentSymbol == null) {
                parentSymbol = classes.get(parentName);
            }

            if (parentSymbol == null || !(parentSymbol instanceof ClassSymbol)) {
                SymbolTable.error(classDefCtx, parentToken, "Class " + className + " has undefined parent " + parentName);
                continue;
            }

            classSymbol.setParent((ClassSymbol) parentSymbol);
        }

        // Check for inheritance cycles
        for (ClassSymbol classSymbol : classes.values()) {
            if (hasCycle(classSymbol)) {
                // Find the context for this class
                for (var classDefCtx : ctx.classDefine()) {
                    if (classDefCtx.type.getText().equals(classSymbol.getName())) {
                        SymbolTable.error(classDefCtx, classDefCtx.type, "Inheritance cycle for class " + classSymbol.getName());
                        break;
                    }
                }
            }
        }

        // If there are errors at this point, stop
        if (SymbolTable.hasSemanticErrors()) {
            return;
        }

        // Add all classes to global scope
        for (ClassSymbol classSymbol : classes.values()) {
            SymbolTable.globals.add(classSymbol);
        }
    }

    private boolean hasCycle(ClassSymbol classSymbol) {
        Set<ClassSymbol> visited = new HashSet<>();
        ClassSymbol current = classSymbol;

        while (current != null) {
            if (visited.contains(current)) {
                return true;
            }
            visited.add(current);
            current = current.getParent();
        }

        return false;
    }

    // Pass 2: Process attributes and methods
    public void pass2(CoolParser.ProgramContext ctx) {
        // Sub-pass 2a: Define all attributes and methods (without inheritance checks for attributes)
        for (var classDefCtx : ctx.classDefine()) {
            String className = classDefCtx.type.getText();
            currentClass = classes.get(className);

            if (currentClass == null) {
                // Look in global scope
                Symbol sym = SymbolTable.globals.lookup(className);
                if (sym instanceof ClassSymbol) {
                    currentClass = (ClassSymbol) sym;
                } else {
                    continue;
                }
            }

            // Process attributes first (without inheritance checks)
            for (var feature : classDefCtx.feature()) {
                if (feature instanceof CoolParser.AttributeContext) {
                    processAttributeDefinition((CoolParser.AttributeContext) feature);
                }
            }

            // Process methods
            for (var feature : classDefCtx.feature()) {
                if (feature instanceof CoolParser.MethodContext) {
                    processMethod((CoolParser.MethodContext) feature);
                }
            }
        }

        // Sub-pass 2b: Check for inherited attribute redefinitions
        for (var classDefCtx : ctx.classDefine()) {
            String className = classDefCtx.type.getText();
            currentClass = classes.get(className);

            if (currentClass == null) {
                Symbol sym = SymbolTable.globals.lookup(className);
                if (sym instanceof ClassSymbol) {
                    currentClass = (ClassSymbol) sym;
                } else {
                    continue;
                }
            }

            for (var feature : classDefCtx.feature()) {
                if (feature instanceof CoolParser.AttributeContext) {
                    checkInheritedAttribute((CoolParser.AttributeContext) feature);
                }
            }
        }
    }

    private void processAttributeDefinition(CoolParser.AttributeContext ctx) {
        String attrName = ctx.name.getText();
        Token attrToken = ctx.name;

        // Check for illegal name "self"
        if (attrName.equals("self")) {
            SymbolTable.error(ctx, attrToken, "Class " + currentClass.getName() + " has attribute with illegal name self");
            return;
        }

        // Try to add attribute to current class (checks local scope only)
        AttributeSymbol attrSymbol = new AttributeSymbol(attrName);
        boolean added = currentClass.addAttribute(attrSymbol);

        if (!added) {
            // Redefinition in same class
            SymbolTable.error(ctx, attrToken, "Class " + currentClass.getName() + " redefines attribute " + attrName);
            return;
        }

        // Check for undefined type
        String typeName = ctx.type.getText();
        Symbol typeSymbol = SymbolTable.globals.lookup(typeName);
        if (typeSymbol == null || !(typeSymbol instanceof TypeSymbol)) {
            SymbolTable.error(ctx, ctx.type, "Class " + currentClass.getName() + " has attribute " + attrName + " with undefined type " + typeName);
            return;
        }

        attrSymbol.setType((TypeSymbol) typeSymbol);
    }

    private void checkInheritedAttribute(CoolParser.AttributeContext ctx) {
        String attrName = ctx.name.getText();
        Token attrToken = ctx.name;

        // Skip if this attribute had errors
        if (attrName.equals("self")) {
            return;
        }

        // Check if this attribute exists locally (was successfully added)
        Symbol localAttr = currentClass.getAttributeScope().lookup(attrName);
        if (localAttr == null) {
            return; // Attribute wasn't added (had errors)
        }

        // Check if attribute is inherited
        Symbol inheritedAttr = currentClass.getParent() != null ? currentClass.getParent().lookupAttribute(attrName) : null;

        if (inheritedAttr != null) {
            // We're redefining an inherited attribute
            SymbolTable.error(ctx, attrToken, "Class " + currentClass.getName() + " redefines inherited attribute " + attrName);
        }
    }

    private void processMethod(CoolParser.MethodContext ctx) {
        String methodName = ctx.name.getText();
        Token methodToken = ctx.name;

        // Check for redefinition in same class
        if (currentClass.getMethods().containsKey(methodName)) {
            SymbolTable.error(ctx, methodToken, "Class " + currentClass.getName() + " redefines method " + methodName);
            return;
        }

        // Check for undefined return type
        String returnTypeName = ctx.type.getText();
        Symbol returnTypeSymbol = SymbolTable.globals.lookup(returnTypeName);
        if (returnTypeSymbol == null || !(returnTypeSymbol instanceof TypeSymbol)) {
            SymbolTable.error(ctx, ctx.type, "Class " + currentClass.getName() + " has method " + methodName + " with undefined return type " + returnTypeName);
            return;
        }

        MethodSymbol methodSymbol = new MethodSymbol(methodName, currentClass);
        methodSymbol.setReturnType((TypeSymbol) returnTypeSymbol);

        // Process formals
        Set<String> formalNames = new HashSet<>();
        for (var formal : ctx.formal()) {
            String formalName = formal.name.getText();
            Token formalToken = formal.name;

            // Check for illegal name "self"
            if (formalName.equals("self")) {
                SymbolTable.error(formal, formalToken, "Method " + methodName + " of class " + currentClass.getName() + " has formal parameter with illegal name self");
                continue;
            }

            // Check for redefinition
            if (formalNames.contains(formalName)) {
                SymbolTable.error(formal, formalToken, "Method " + methodName + " of class " + currentClass.getName() + " redefines formal parameter " + formalName);
                continue;
            }

            // Check for SELF_TYPE
            String formalTypeName = formal.type.getText();
            if (formalTypeName.equals("SELF_TYPE")) {
                SymbolTable.error(formal, formal.type, "Method " + methodName + " of class " + currentClass.getName() + " has formal parameter " + formalName + " with illegal type SELF_TYPE");
                continue;
            }

            // Check for undefined type
            Symbol formalTypeSymbol = SymbolTable.globals.lookup(formalTypeName);
            if (formalTypeSymbol == null || !(formalTypeSymbol instanceof TypeSymbol)) {
                SymbolTable.error(formal, formal.type, "Method " + methodName + " of class " + currentClass.getName() + " has formal parameter " + formalName + " with undefined type " + formalTypeName);
                continue;
            }

            FormalSymbol formalSymbol = new FormalSymbol(formalName);
            formalSymbol.setType((TypeSymbol) formalTypeSymbol);
            methodSymbol.addFormal(formalSymbol);
            formalNames.add(formalName);
        }

        // Check for method overriding issues
        MethodSymbol parentMethod = currentClass.getParent() != null ? currentClass.getParent().lookupMethod(methodName) : null;
        if (parentMethod != null) {
            // Check parameter count
            if (parentMethod.getFormals().size() != methodSymbol.getFormals().size()) {
                SymbolTable.error(ctx, methodToken, "Class " + currentClass.getName() + " overrides method " + methodName + " with different number of formal parameters");
                return;
            }

            // Check parameter types
            for (int i = 0; i < methodSymbol.getFormals().size(); i++) {
                FormalSymbol newFormal = methodSymbol.getFormals().get(i);
                FormalSymbol oldFormal = parentMethod.getFormals().get(i);

                if (!newFormal.getType().getName().equals(oldFormal.getType().getName())) {
                    // Point to the type token of the parameter
                    Token formalTypeToken = ctx.formal(i).type;
                    SymbolTable.error(ctx, formalTypeToken, "Class " + currentClass.getName() + " overrides method " + methodName + " but changes type of formal parameter " + newFormal.getName() + " from " + oldFormal.getType().getName() + " to " + newFormal.getType().getName());
                    return;
                }
            }

            // Check return type
            if (!methodSymbol.getReturnType().getName().equals(parentMethod.getReturnType().getName())) {
                // Point to the return type token
                SymbolTable.error(ctx, ctx.type, "Class " + currentClass.getName() + " overrides method " + methodName + " but changes return type from " + parentMethod.getReturnType().getName() + " to " + methodSymbol.getReturnType().getName());
                return;
            }
        }

        currentClass.addMethod(methodSymbol);
    }
}
