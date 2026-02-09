package cool.compiler;

import org.antlr.v4.runtime.Token;
import cool.parser.CoolParser;
import cool.parser.CoolParserBaseVisitor;
import cool.structures.*;

import java.util.*;

public class TypeCheckingVisitor extends CoolParserBaseVisitor<TypeSymbol> {
    private ClassSymbol currentClass;
    private Scope currentScope;
    private static final ErrorType ERROR_TYPE = new ErrorType();

    public void pass3(CoolParser.ProgramContext ctx) {
        for (var classDefCtx : ctx.classDefine()) {
            String className = classDefCtx.type.getText();
            Symbol sym = SymbolTable.globals.lookup(className);

            if (sym == null || !(sym instanceof ClassSymbol)) {
                continue;
            }

            currentClass = (ClassSymbol) sym;

            // Create a scope with self for attribute initializations
            Scope attrScope = new DefaultScope(currentClass.getAttributeScope());
            VariableSymbol attrSelfSymbol = new VariableSymbol("self");
            // self has type SELF_TYPE
            Symbol selfType = SymbolTable.globals.lookup("SELF_TYPE");
            attrSelfSymbol.setType((TypeSymbol) selfType);
            attrScope.add(attrSelfSymbol);
            currentScope = attrScope;

            // Check attribute initializations
            for (var feature : classDefCtx.feature()) {
                if (feature instanceof CoolParser.AttributeContext) {
                    CoolParser.AttributeContext attrCtx = (CoolParser.AttributeContext) feature;
                    if (attrCtx.init != null) {
                        TypeSymbol initType = visit(attrCtx.init);
                        if (initType != null) {
                            String attrTypeName = attrCtx.type.getText();
                            Symbol attrTypeSymbol = SymbolTable.globals.lookup(attrTypeName);
                            if (attrTypeSymbol instanceof TypeSymbol) {
                                // Don't report errors if either type is ErrorType (cascading error suppression)
                                if (!(initType instanceof ErrorType) && !(attrTypeSymbol instanceof ErrorType)) {
                                    if (!isSelfTypeCompatible(initType, (TypeSymbol) attrTypeSymbol)) {
                                        // Point to the initialization expression
                                        SymbolTable.error(attrCtx, attrCtx.init.start, "Type " + initType.getName() + " of initialization expression of attribute " + attrCtx.name.getText() + " is incompatible with declared type " + attrTypeName);
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Reset to attribute scope for methods
            currentScope = currentClass.getAttributeScope();

            // Check method bodies
            for (var feature : classDefCtx.feature()) {
                if (feature instanceof CoolParser.MethodContext) {
                    CoolParser.MethodContext methodCtx = (CoolParser.MethodContext) feature;
                    String methodName = methodCtx.name.getText();
                    // Only type-check methods defined in this class (not inherited)
                    
                    MethodSymbol method = currentClass.getMethods().get(methodName);

                    if (method == null) {
                        // Method was not successfully added (had definition errors)
                        continue;
                    }

                    // Create new scope for method
                    Scope methodScope = new DefaultScope(currentScope);

                    // Add formals to scope
                    for (FormalSymbol formal : method.getFormals()) {
                        methodScope.add(formal);
                    }

                    // Add implicit self with type SELF_TYPE
                    VariableSymbol selfSymbol = new VariableSymbol("self");
                    Symbol methodSelfType = SymbolTable.globals.lookup("SELF_TYPE");
                    selfSymbol.setType((TypeSymbol) methodSelfType);
                    methodScope.add(selfSymbol);

                    Scope savedScope = currentScope;
                    currentScope = methodScope;

                    TypeSymbol bodyType = visit(methodCtx.body);

                    currentScope = savedScope;

                    if (bodyType != null && method.getReturnType() != null) {
                        // Don't report errors if either type is ErrorType (cascading error suppression)
                        if (!(bodyType instanceof ErrorType) && !(method.getReturnType() instanceof ErrorType)) {
                            if (!isSelfTypeCompatible(bodyType, method.getReturnType())) {
                                // Point to the body expression's start (the { token)
                                SymbolTable.error(methodCtx, methodCtx.body.start, "Type " + bodyType.getName() + " of the body of method " + methodName + " is incompatible with declared return type " + method.getReturnType().getName());
                            }
                        }
                    }
                }
            }
        }

        // Check for Main class with main method
        Symbol mainClassSym = SymbolTable.globals.lookup("Main");
        if (mainClassSym == null || !(mainClassSym instanceof ClassSymbol)) {
            SymbolTable.error("No method main in class Main");
        } else {
            ClassSymbol mainClass = (ClassSymbol) mainClassSym;
            MethodSymbol mainMethod = mainClass.lookupMethod("main");
            if (mainMethod == null) {
                SymbolTable.error("No method main in class Main");
            }
        }
    }

    private boolean isSubtype(TypeSymbol child, ClassSymbol parent) {
        // ErrorType is compatible with everything to suppress cascading errors
        if (child instanceof ErrorType || parent instanceof ErrorType) {
            return true;
        }

        // Handle SelfType
        if (child instanceof SelfType) {
            // SELF_TYPE(C) ≤ C where C is current class
            // For our purposes, SELF_TYPE is compatible with current class and its supertypes
            if (parent instanceof ClassSymbol) {
                return currentClass.isSubclassOf(parent);
            }
            return false;
        }

        if (!(child instanceof ClassSymbol)) {
            return false;
        }
        return ((ClassSymbol) child).isSubclassOf(parent);
    }

    private boolean isSelfTypeCompatible(TypeSymbol child, TypeSymbol parent) {
        // Special handling for SELF_TYPE assignments
        if (parent instanceof SelfType && child instanceof SelfType) {
            // SELF_TYPE can be assigned to SELF_TYPE
            return true;
        }

        if (parent instanceof SelfType && !(child instanceof SelfType)) {
            // Non-SELF_TYPE cannot be assigned to SELF_TYPE
            return false;
        }

        // For non-SELF_TYPE parents, use regular subtype check
        if (parent instanceof ClassSymbol) {
            if (child instanceof SelfType) {
                // SELF_TYPE(C) can be assigned to C
                return currentClass.isSubclassOf((ClassSymbol) parent);
            }
            if (child instanceof ClassSymbol) {
                return ((ClassSymbol) child).isSubclassOf((ClassSymbol) parent);
            }
        }

        return false;
    }

    private ClassSymbol leastUpperBound(ClassSymbol a, ClassSymbol b) {
        if (a == null) return b;
        if (b == null) return a;

        Set<ClassSymbol> ancestors = new HashSet<>();
        ClassSymbol current = a;
        while (current != null) {
            ancestors.add(current);
            current = current.getParent();
        }

        current = b;
        while (current != null) {
            if (ancestors.contains(current)) {
                return current;
            }
            current = current.getParent();
        }

        return (ClassSymbol) SymbolTable.globals.lookup("Object");
    }

    @Override
    public TypeSymbol visitId(CoolParser.IdContext ctx) {
        String name = ctx.name.getText();
        Symbol symbol = currentScope.lookup(name);

        if (symbol == null) {
            SymbolTable.error(ctx, ctx.name, "Undefined identifier " + name);
            // Return Int to avoid cascading errors in arithmetic expressions
            return (ClassSymbol) SymbolTable.globals.lookup("Int");
        }

        if (symbol instanceof AttributeSymbol) {
            return ((AttributeSymbol) symbol).getType();
        } else if (symbol instanceof VariableSymbol) {
            return ((VariableSymbol) symbol).getType();
        } else if (symbol instanceof FormalSymbol) {
            return ((FormalSymbol) symbol).getType();
        }

        return (ClassSymbol) SymbolTable.globals.lookup("Object");
    }

    @Override
    public TypeSymbol visitInt(CoolParser.IntContext ctx) {
        return (ClassSymbol) SymbolTable.globals.lookup("Int");
    }

    @Override
    public TypeSymbol visitString(CoolParser.StringContext ctx) {
        return (ClassSymbol) SymbolTable.globals.lookup("String");
    }

    @Override
    public TypeSymbol visitTrue(CoolParser.TrueContext ctx) {
        return (ClassSymbol) SymbolTable.globals.lookup("Bool");
    }

    @Override
    public TypeSymbol visitFalse(CoolParser.FalseContext ctx) {
        return (ClassSymbol) SymbolTable.globals.lookup("Bool");
    }

    @Override
    public TypeSymbol visitNew(CoolParser.NewContext ctx) {
        String typeName = ctx.type.getText();
        Symbol typeSymbol = SymbolTable.globals.lookup(typeName);

        if (typeSymbol == null || !(typeSymbol instanceof TypeSymbol)) {
            SymbolTable.error(ctx, ctx.type, "new is used with undefined type " + typeName);
            // Return ErrorType to suppress cascading errors
            return ERROR_TYPE;
        }

        return (TypeSymbol) typeSymbol;
    }

    @Override
    public TypeSymbol visitIsvoid(CoolParser.IsvoidContext ctx) {
        visit(ctx.e);
        return (ClassSymbol) SymbolTable.globals.lookup("Bool");
    }

    @Override
    public TypeSymbol visitParen(CoolParser.ParenContext ctx) {
        return visit(ctx.e);
    }

    @Override
    public TypeSymbol visitNegate(CoolParser.NegateContext ctx) {
        TypeSymbol exprType = visit(ctx.e);
        ClassSymbol intClass = (ClassSymbol) SymbolTable.globals.lookup("Int");

        if (exprType == null || !exprType.getName().equals("Int")) {
            // Point to the operand expression
            SymbolTable.error(ctx, ctx.e.start, "Operand of ~ has type " + (exprType != null ? exprType.getName() : "Object") + " instead of Int");
        }

        return intClass;
    }

    @Override
    public TypeSymbol visitMult(CoolParser.MultContext ctx) {
        return checkArithmeticOp(ctx, ctx.e1, ctx.e2, ctx.MULT().getSymbol(), "*");
    }

    @Override
    public TypeSymbol visitDiv(CoolParser.DivContext ctx) {
        return checkArithmeticOp(ctx, ctx.e1, ctx.e2, ctx.DIV().getSymbol(), "/");
    }

    @Override
    public TypeSymbol visitPlus(CoolParser.PlusContext ctx) {
        return checkArithmeticOp(ctx, ctx.e1, ctx.e2, ctx.PLUS().getSymbol(), "+");
    }

    @Override
    public TypeSymbol visitMinus(CoolParser.MinusContext ctx) {
        return checkArithmeticOp(ctx, ctx.e1, ctx.e2, ctx.MINUS().getSymbol(), "-");
    }

    private TypeSymbol checkArithmeticOp(CoolParser.ExprContext ctx, CoolParser.ExprContext e1, CoolParser.ExprContext e2, Token opToken, String opName) {
        TypeSymbol type1 = visit(e1);
        TypeSymbol type2 = visit(e2);
        ClassSymbol intClass = (ClassSymbol) SymbolTable.globals.lookup("Int");

        if (type1 == null || type1 instanceof SelfType || !type1.getName().equals("Int")) {
            // Point to the left operand
            SymbolTable.error(ctx, e1.start, "Operand of " + opName + " has type " + (type1 != null ? type1.getName() : "Object") + " instead of Int");
        }

        if (type2 == null || type2 instanceof SelfType || !type2.getName().equals("Int")) {
            // Point to the right operand
            SymbolTable.error(ctx, e2.start, "Operand of " + opName + " has type " + (type2 != null ? type2.getName() : "Object") + " instead of Int");
        }

        return intClass;
    }

    @Override
    public TypeSymbol visitLessThan(CoolParser.LessThanContext ctx) {
        return checkRelationalOp(ctx, ctx.e1, ctx.e2, ctx.LT().getSymbol(), "<");
    }

    @Override
    public TypeSymbol visitLessEqual(CoolParser.LessEqualContext ctx) {
        return checkRelationalOp(ctx, ctx.e1, ctx.e2, ctx.LE().getSymbol(), "<=");
    }

    private TypeSymbol checkRelationalOp(CoolParser.ExprContext ctx, CoolParser.ExprContext e1, CoolParser.ExprContext e2, Token opToken, String opName) {
        TypeSymbol type1 = visit(e1);
        TypeSymbol type2 = visit(e2);
        ClassSymbol boolClass = (ClassSymbol) SymbolTable.globals.lookup("Bool");

        if (type1 == null || !type1.getName().equals("Int")) {
            // Point to the left operand
            SymbolTable.error(ctx, e1.start, "Operand of " + opName + " has type " + (type1 != null ? type1.getName() : "Object") + " instead of Int");
        }

        if (type2 == null || !type2.getName().equals("Int")) {
            // Point to the right operand
            SymbolTable.error(ctx, e2.start, "Operand of " + opName + " has type " + (type2 != null ? type2.getName() : "Object") + " instead of Int");
        }

        return boolClass;
    }

    @Override
    public TypeSymbol visitEqual(CoolParser.EqualContext ctx) {
        TypeSymbol type1 = visit(ctx.e1);
        TypeSymbol type2 = visit(ctx.e2);
        ClassSymbol boolClass = (ClassSymbol) SymbolTable.globals.lookup("Bool");

        if (type1 != null && type2 != null) {
            boolean isType1Basic = type1.getName().equals("Int") || type1.getName().equals("String") || type1.getName().equals("Bool");
            boolean isType2Basic = type2.getName().equals("Int") || type2.getName().equals("String") || type2.getName().equals("Bool");

            if ((isType1Basic || isType2Basic) && !type1.getName().equals(type2.getName())) {
                SymbolTable.error(ctx, ctx.EQUAL().getSymbol(), "Cannot compare " + type1.getName() + " with " + type2.getName());
            }
        }

        return boolClass;
    }

    @Override
    public TypeSymbol visitNot(CoolParser.NotContext ctx) {
        TypeSymbol exprType = visit(ctx.e);
        ClassSymbol boolClass = (ClassSymbol) SymbolTable.globals.lookup("Bool");

        if (exprType == null || !exprType.getName().equals("Bool")) {
            // Point to the operand expression
            SymbolTable.error(ctx, ctx.e.start, "Operand of not has type " + (exprType != null ? exprType.getName() : "Object") + " instead of Bool");
        }

        return boolClass;
    }

    @Override
    public TypeSymbol visitAssign(CoolParser.AssignContext ctx) {
        String varName = ctx.name.getText();

        if (varName.equals("self")) {
            SymbolTable.error(ctx, ctx.name, "Cannot assign to self");
            return (ClassSymbol) SymbolTable.globals.lookup("Object");
        }

        Symbol varSymbol = currentScope.lookup(varName);
        TypeSymbol exprType = visit(ctx.e);

        if (varSymbol == null) {
            SymbolTable.error(ctx, ctx.name, "Undefined identifier " + varName);
            return exprType != null ? exprType : (ClassSymbol) SymbolTable.globals.lookup("Object");
        }

        TypeSymbol varType = null;
        if (varSymbol instanceof AttributeSymbol) {
            varType = ((AttributeSymbol) varSymbol).getType();
        } else if (varSymbol instanceof VariableSymbol) {
            varType = ((VariableSymbol) varSymbol).getType();
        } else if (varSymbol instanceof FormalSymbol) {
            varType = ((FormalSymbol) varSymbol).getType();
        }

        if (varType != null && exprType != null) {
            // Don't report errors if either type is ErrorType (cascading error suppression)
            if (!(exprType instanceof ErrorType) && !(varType instanceof ErrorType)) {
                if (!isSelfTypeCompatible(exprType, varType)) {
                    // Point to the expression being assigned
                    SymbolTable.error(ctx, ctx.e.start, "Type " + exprType.getName() + " of assigned expression is incompatible with declared type " + varType.getName() + " of identifier " + varName);
                }
            }
        }

        return exprType;
    }

    @Override
    public TypeSymbol visitIf(CoolParser.IfContext ctx) {
        TypeSymbol condType = visit(ctx.cond);
        ClassSymbol boolClass = (ClassSymbol) SymbolTable.globals.lookup("Bool");

        if (condType == null || !condType.getName().equals("Bool")) {
            // Point to the condition expression
            SymbolTable.error(ctx, ctx.cond.start, "If condition has type " + (condType != null ? condType.getName() : "Object") + " instead of Bool");
        }

        TypeSymbol thenType = visit(ctx.thenBranch);
        TypeSymbol elseType = visit(ctx.elseBranch);

        // If both branches are SELF_TYPE, the result is SELF_TYPE
        if (thenType instanceof SelfType && elseType instanceof SelfType) {
            return thenType; // SELF_TYPE
        }

        // Resolve SELF_TYPE to current class for LUB computation
        ClassSymbol thenClass = thenType instanceof SelfType ? currentClass : (ClassSymbol) thenType;
        ClassSymbol elseClass = elseType instanceof SelfType ? currentClass : (ClassSymbol) elseType;

        if (thenClass != null && elseClass != null) {
            return leastUpperBound(thenClass, elseClass);
        }

        return thenType != null ? thenType : (ClassSymbol) SymbolTable.globals.lookup("Object");
    }

    @Override
    public TypeSymbol visitWhile(CoolParser.WhileContext ctx) {
        TypeSymbol condType = visit(ctx.cond);
        ClassSymbol boolClass = (ClassSymbol) SymbolTable.globals.lookup("Bool");

        if (condType == null || !condType.getName().equals("Bool")) {
            // Point to the condition expression
            SymbolTable.error(ctx, ctx.cond.start, "While condition has type " + (condType != null ? condType.getName() : "Object") + " instead of Bool");
        }

        visit(ctx.body);
        return (ClassSymbol) SymbolTable.globals.lookup("Object");
    }

    @Override
    public TypeSymbol visitBlock(CoolParser.BlockContext ctx) {
        TypeSymbol lastType = null;
        for (var expr : ctx.expr()) {
            lastType = visit(expr);
        }
        return lastType != null ? lastType : (ClassSymbol) SymbolTable.globals.lookup("Object");
    }

    @Override
    public TypeSymbol visitLet(CoolParser.LetContext ctx) {
        Scope letScope = new DefaultScope(currentScope);

        // Process each let variable
        for (var letVar : ctx.letVariable()) {
            String varName = letVar.name.getText();

            if (varName.equals("self")) {
                SymbolTable.error(letVar, letVar.name, "Let variable has illegal name self");
                continue;
            }

            String typeName = letVar.type.getText();
            Symbol typeSymbol = SymbolTable.globals.lookup(typeName);

            if (typeSymbol == null || !(typeSymbol instanceof TypeSymbol)) {
                SymbolTable.error(letVar, letVar.type, "Let variable " + varName + " has undefined type " + typeName);
                continue;
            }

            // Evaluate initialization expression BEFORE adding the variable to scope
            if (letVar.init != null) {
                // Use letScope which has previous variables but not this one yet
                Scope savedScope = currentScope;
                currentScope = letScope;
                TypeSymbol initType = visit(letVar.init);
                currentScope = savedScope;

                if (initType != null && typeSymbol instanceof TypeSymbol) {
                    if (!isSelfTypeCompatible(initType, (TypeSymbol) typeSymbol)) {
                        // Point to the initialization expression
                        SymbolTable.error(letVar, letVar.init.start, "Type " + initType.getName() + " of initialization expression of identifier " + varName + " is incompatible with declared type " + typeName);
                    }
                }
            }

            // NOW add the variable to the scope for subsequent variables and body
            VariableSymbol varSymbol = new VariableSymbol(varName);
            varSymbol.setType((TypeSymbol) typeSymbol);
            letScope.add(varSymbol);
        }

        Scope savedScope = currentScope;
        currentScope = letScope;
        TypeSymbol bodyType = visit(ctx.body);
        currentScope = savedScope;

        return bodyType != null ? bodyType : (ClassSymbol) SymbolTable.globals.lookup("Object");
    }

    @Override
    public TypeSymbol visitCase(CoolParser.CaseContext ctx) {
        visit(ctx.cond);

        ClassSymbol resultType = null;

        for (var branch : ctx.branch()) {
            String varName = branch.name.getText();

            if (varName.equals("self")) {
                SymbolTable.error(branch, branch.name, "Case variable has illegal name self");
                continue;
            }

            String typeName = branch.type.getText();

            if (typeName.equals("SELF_TYPE")) {
                SymbolTable.error(branch, branch.type, "Case variable " + varName + " has illegal type SELF_TYPE");
                continue;
            }

            Symbol typeSymbol = SymbolTable.globals.lookup(typeName);

            if (typeSymbol == null || !(typeSymbol instanceof TypeSymbol)) {
                SymbolTable.error(branch, branch.type, "Case variable " + varName + " has undefined type " + typeName);
                continue;
            }

            Scope branchScope = new DefaultScope(currentScope);
            VariableSymbol varSymbol = new VariableSymbol(varName);
            varSymbol.setType((TypeSymbol) typeSymbol);
            branchScope.add(varSymbol);

            Scope savedScope = currentScope;
            currentScope = branchScope;
            TypeSymbol branchType = visit(branch.body);
            currentScope = savedScope;

            if (branchType instanceof ClassSymbol) {
                resultType = leastUpperBound(resultType, (ClassSymbol) branchType);
            }
        }

        return resultType != null ? resultType : (ClassSymbol) SymbolTable.globals.lookup("Object");
    }

    @Override
    public TypeSymbol visitExplicitDispatch(CoolParser.ExplicitDispatchContext ctx) {
        // Handle both dynamic and static dispatch
        TypeSymbol exprType = visit(ctx.expr(0));
        ClassSymbol dispatchClass = null;
        boolean receiverIsSelfType = exprType instanceof SelfType;

        // Check for static dispatch
        if (ctx.type != null) {
            String staticTypeName = ctx.type.getText();

            if (staticTypeName.equals("SELF_TYPE")) {
                SymbolTable.error(ctx, ctx.type, "Type of static dispatch cannot be SELF_TYPE");
                return (ClassSymbol) SymbolTable.globals.lookup("Object");
            }

            Symbol staticTypeSymbol = SymbolTable.globals.lookup(staticTypeName);
            if (staticTypeSymbol == null || !(staticTypeSymbol instanceof ClassSymbol)) {
                SymbolTable.error(ctx, ctx.type, "Type " + staticTypeName + " of static dispatch is undefined");
                return (ClassSymbol) SymbolTable.globals.lookup("Object");
            }

            dispatchClass = (ClassSymbol) staticTypeSymbol;

            // Resolve SELF_TYPE to currentClass for subclass check
            ClassSymbol resolvedExprType = exprType instanceof SelfType ? currentClass : (ClassSymbol) exprType;
            // Check that static type is a superclass of expression type
            if (resolvedExprType != null && !resolvedExprType.isSubclassOf(dispatchClass)) {
                SymbolTable.error(ctx, ctx.type, "Type " + staticTypeName + " of static dispatch is not a superclass of type " + exprType.getName());
                return (ClassSymbol) SymbolTable.globals.lookup("Object");
            }
        } else {
            // Resolve SELF_TYPE to currentClass for method lookup
            if (exprType instanceof SelfType) {
                dispatchClass = currentClass;
            } else if (exprType instanceof ClassSymbol) {
                dispatchClass = (ClassSymbol) exprType;
            } else {
                return (ClassSymbol) SymbolTable.globals.lookup("Object");
            }
        }

        String methodName = ctx.method.getText();
        MethodSymbol method = dispatchClass.lookupMethod(methodName);

        if (method == null) {
            SymbolTable.error(ctx, ctx.method, "Undefined method " + methodName + " in class " + dispatchClass.getName());
            return (ClassSymbol) SymbolTable.globals.lookup("Object");
        }

        // Check argument count (skip first expr which is the receiver)
        int argCount = ctx.expr().size() - 1;
        if (argCount != method.getFormals().size()) {
            SymbolTable.error(ctx, ctx.method, "Method " + methodName + " of class " + dispatchClass.getName() + " is applied to wrong number of arguments");
            return method.getReturnType();
        }

        // Check argument types
        for (int i = 0; i < method.getFormals().size(); i++) {
            TypeSymbol argType = visit(ctx.expr(i + 1));
            FormalSymbol formal = method.getFormals().get(i);

            if (argType != null && formal.getType() instanceof ClassSymbol) {
                if (!isSubtype(argType, (ClassSymbol) formal.getType())) {
                    // Point to the argument expression
                    SymbolTable.error(ctx, ctx.expr(i + 1).start, "In call to method " + methodName + " of class " + dispatchClass.getName() + ", actual type " + argType.getName() + " of formal parameter " + formal.getName() + " is incompatible with declared type " + formal.getType().getName());
                }
            }
        }

        // Handle SELF_TYPE in return type
        TypeSymbol returnType = method.getReturnType();
        if (returnType instanceof SelfType) {
            // SELF_TYPE resolves to the receiver's type
            // If the receiver is SELF_TYPE, return SELF_TYPE
            // Otherwise, return the receiver's concrete type
            if (receiverIsSelfType) {
                return returnType; // Keep as SELF_TYPE
            } else {
                // Resolve to the receiver's actual type
                return exprType;
            }
        }
        return returnType;
    }

    @Override
    public TypeSymbol visitImplicitDispatch(CoolParser.ImplicitDispatchContext ctx) {
        // Implicit self dispatch
        ClassSymbol dispatchClass = currentClass;
        String methodName = ctx.method.getText();
        MethodSymbol method = dispatchClass.lookupMethod(methodName);

        if (method == null) {
            SymbolTable.error(ctx, ctx.method, "Undefined method " + methodName + " in class " + dispatchClass.getName());
            return (ClassSymbol) SymbolTable.globals.lookup("Object");
        }

        // Check argument count
        int argCount = ctx.expr().size();
        if (argCount != method.getFormals().size()) {
            SymbolTable.error(ctx, ctx.method, "Method " + methodName + " of class " + dispatchClass.getName() + " is applied to wrong number of arguments");
            return method.getReturnType();
        }

        // Check argument types
        for (int i = 0; i < method.getFormals().size(); i++) {
            TypeSymbol argType = visit(ctx.expr(i));
            FormalSymbol formal = method.getFormals().get(i);

            if (argType != null && formal.getType() instanceof ClassSymbol) {
                if (!isSubtype(argType, (ClassSymbol) formal.getType())) {
                    // Point to the argument expression
                    SymbolTable.error(ctx, ctx.expr(i).start, "In call to method " + methodName + " of class " + dispatchClass.getName() + ", actual type " + argType.getName() + " of formal parameter " + formal.getName() + " is incompatible with declared type " + formal.getType().getName());
                }
            }
        }

        // Handle SELF_TYPE in return type
        // For implicit dispatch, the receiver is always self (SELF_TYPE)
        // So we return SELF_TYPE if the method returns SELF_TYPE
        return method.getReturnType();
    }
}
