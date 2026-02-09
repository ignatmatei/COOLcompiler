package cool.structures;

import java.io.File;

import org.antlr.v4.runtime.*;

import cool.compiler.Compiler;
import cool.parser.CoolParser;

public class SymbolTable {
    public static Scope globals;
    
    private static boolean semanticErrors;
    
    public static void defineBasicClasses() {
        globals = new DefaultScope(null);
        semanticErrors = false;

        // Create SELF_TYPE symbol
        SelfType selfType = new SelfType();

        // Create basic classes
        ClassSymbol objectClass = new ClassSymbol("Object");
        ClassSymbol ioClass = new ClassSymbol("IO");
        ClassSymbol intClass = new ClassSymbol("Int");
        ClassSymbol stringClass = new ClassSymbol("String");
        ClassSymbol boolClass = new ClassSymbol("Bool");

        // Set up inheritance
        ioClass.setParent(objectClass);
        intClass.setParent(objectClass);
        stringClass.setParent(objectClass);
        boolClass.setParent(objectClass);

        // Add Object methods
        MethodSymbol abort = new MethodSymbol("abort", objectClass);
        abort.setReturnType(objectClass);
        objectClass.addMethod(abort);

        MethodSymbol typeName = new MethodSymbol("type_name", objectClass);
        typeName.setReturnType(stringClass);
        objectClass.addMethod(typeName);

        MethodSymbol copy = new MethodSymbol("copy", objectClass);
        copy.setReturnType(selfType); // Returns SELF_TYPE
        objectClass.addMethod(copy);

        // Add IO methods
        MethodSymbol outString = new MethodSymbol("out_string", ioClass);
        FormalSymbol outStringParam = new FormalSymbol("x");
        outStringParam.setType(stringClass);
        outString.addFormal(outStringParam);
        outString.setReturnType(selfType); // Returns SELF_TYPE
        ioClass.addMethod(outString);

        MethodSymbol outInt = new MethodSymbol("out_int", ioClass);
        FormalSymbol outIntParam = new FormalSymbol("x");
        outIntParam.setType(intClass);
        outInt.addFormal(outIntParam);
        outInt.setReturnType(selfType); // Returns SELF_TYPE
        ioClass.addMethod(outInt);

        MethodSymbol inString = new MethodSymbol("in_string", ioClass);
        inString.setReturnType(stringClass);
        ioClass.addMethod(inString);

        MethodSymbol inInt = new MethodSymbol("in_int", ioClass);
        inInt.setReturnType(intClass);
        ioClass.addMethod(inInt);

        // Add String methods
        MethodSymbol length = new MethodSymbol("length", stringClass);
        length.setReturnType(intClass);
        stringClass.addMethod(length);

        MethodSymbol concat = new MethodSymbol("concat", stringClass);
        FormalSymbol concatParam = new FormalSymbol("s");
        concatParam.setType(stringClass);
        concat.addFormal(concatParam);
        concat.setReturnType(stringClass);
        stringClass.addMethod(concat);

        MethodSymbol substr = new MethodSymbol("substr", stringClass);
        FormalSymbol substrParam1 = new FormalSymbol("i");
        substrParam1.setType(intClass);
        substr.addFormal(substrParam1);
        FormalSymbol substrParam2 = new FormalSymbol("l");
        substrParam2.setType(intClass);
        substr.addFormal(substrParam2);
        substr.setReturnType(stringClass);
        stringClass.addMethod(substr);

        // Add all classes to global scope
        globals.add(objectClass);
        globals.add(ioClass);
        globals.add(intClass);
        globals.add(stringClass);
        globals.add(boolClass);

        // Add SELF_TYPE to global scope
        globals.add(selfType);
    }
    
    /**
     * Displays a semantic error message.
     * 
     * @param ctx Used to determine the enclosing class context of this error,
     *            which knows the file name in which the class was defined.
     * @param info Used for line and column information.
     * @param str The error message.
     */
    public static void error(ParserRuleContext ctx, Token info, String str) {
        while (! (ctx.getParent() instanceof CoolParser.ProgramContext))
            ctx = ctx.getParent();
        
        String message = "\"" + new File(Compiler.fileNames.get(ctx)).getName()
                + "\", line " + info.getLine()
                + ":" + (info.getCharPositionInLine() + 1)
                + ", Semantic error: " + str;
        
        System.err.println(message);
        
        semanticErrors = true;
    }
    
    public static void error(String str) {
        String message = "Semantic error: " + str;
        
        System.err.println(message);
        
        semanticErrors = true;
    }
    
    public static boolean hasSemanticErrors() {
        return semanticErrors;
    }
}
