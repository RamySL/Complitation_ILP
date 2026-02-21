package com.paracamplus.ilp1.treecompiler;

import com.paracamplus.ilp1.ast.ASTinteger;
import com.paracamplus.ilp1.ast.ASToperator;
import com.paracamplus.ilp1.ast.ASTsequence;
import com.paracamplus.ilp1.compiler.interfaces.*;
import com.paracamplus.ilp1.compiler.CompilationException;
import com.paracamplus.ilp1.interfaces.IASTblock;
import com.paracamplus.ilp1.interfaces.IASTexpression;
import com.paracamplus.ilp1.interpreter.primitive.TypeOf;
import com.paracamplus.ilp1.treecompiler.interfaces.ITASTvisitor;
import com.paracamplus.ilp1.treecompiler.interfaces.*;
import com.paracamplus.ilp1.treecompiler.tast.*;

import java.util.ArrayList;
import java.util.List;

/**
 * This class depends on CompilerTree to name explicit binary operators, and the .ml file that represents
 * the runtime for concat, casts etc
 */
public class Resolver implements ITASTvisitor<ITASTexpression, Void, ResolutionException> {

    public static final String FCT_NAME_CONCAT = "concat";
    public static final String OP_NAME_PLUS_INT = "ILP_Plus_INT";
    public static final String OP_NAME_PLUS_FLOAT = "ILP_Plus_FLOAT";
    public static final String SUFFIXE_FLOAT = "_FLOAT";
    public static final String SUFFIXE_INT = "_INT";
    public static final String STRING_OF_INT = "string_of_int";
    public static final String STRING_OF_FLOAT = "string_of_float";

    protected final IOperatorEnvironment operatorEnvironment;
    protected final IGlobalVariableEnvironment globalVariableEnvironment;

    public Resolver(IOperatorEnvironment ioe, IGlobalVariableEnvironment igve) {
        this.operatorEnvironment = ioe;
        this.globalVariableEnvironment = igve;
    }

    public TASTprogram resolve(TASTprogram program) throws ResolutionException {
        ITASTexpression newBody = program.getBody().accept(this, null);
        return new TASTprogram(newBody, newBody.getType());
    }

    private TASTstring trueString = new TASTstring("true", Type.STRING);
    private TASTstring falseString = new TASTstring("false", Type.STRING);

    private ITASTexpression unaryInvocation(String name, ITASTexpression arg, Type retType) {
        TASTvariable fn = new TASTvariable(name, retType);
        ITASTexpression[] args = new ITASTexpression[]{arg};
        return new TASTinvocation(fn, args, retType);
    }

    private ITASTexpression
    binaryCast(String name,
               ITASTexpression l, Type lt,
               ITASTexpression r, Type rt,
               Type returnType) {
        ITASTexpression lcast = castIfNeeded(l, lt);
        ITASTexpression rcast = castIfNeeded(r, rt);
        return new TASTbinaryOperation(new ASToperator(name), lcast, rcast, returnType);
    }

    /**
     * Wraps a typed expression `expr` into an invocation that converts it to target type.
     * If no conversion is needed (from == to), returns the original expr.
     */
    private ITASTexpression castIfNeeded(ITASTexpression expr, Type to) {
        Type from = expr.getType();
        if (from == to) return expr;

        String fnName = null;
        if (to == Type.STRING) {
            if (from == Type.INT) fnName = STRING_OF_INT;
            else if (from == Type.FLOAT) fnName = STRING_OF_FLOAT;
            else if (from == Type.BOOL)
                return new TASTalternative(expr, trueString, falseString, Type.STRING);
        } else if (to == Type.FLOAT) {
            if (from == Type.INT) fnName = "float_of_int";
            else if (from == Type.STRING) fnName = "float_of_string";
        } else if (to == Type.INT) {
            if (from == Type.FLOAT) fnName = "int_of_float";
            else if (from == Type.STRING) fnName = "int_of_string";
        } else if (to == Type.BOOL) {
            ITASTexpression[] arr = new ITASTexpression[2];
            arr[0] = expr;
            arr[1] = new TASTboolean("true", Type.BOOL);
            return new TASTsequence(arr, Type.BOOL);
        }
        if (fnName == null) return expr;
        ITASTvariable fnVar = new TASTvariable(fnName, Type.FUNCTION);
        return new TASTinvocation(fnVar, new ITASTexpression[]{expr}, to);
    }

    @Override
    public ITASTexpression visit(ITASTboolean iast, Void data) throws ResolutionException {
        return iast;
    }

    @Override
    public ITASTexpression visit(ITASTinteger iast, Void data) throws ResolutionException {
        return iast;
    }

    @Override
    public ITASTexpression visit(ITASTfloat iast, Void data) throws ResolutionException {
        return iast;
    }

    @Override
    public ITASTexpression visit(ITASTstring iast, Void data) throws ResolutionException {
        return iast;
    }

    @Override
    public ITASTexpression visit(ITASTvariable iast, Void data) throws ResolutionException {
        if (iast.getName().equals("pi")) return new TASTfloat("3.1415926535", Type.FLOAT);
        else if (!this.globalVariableEnvironment.contains(iast)){
            //TODO: trouve une meilleur manière
            // Note: cette branche est faire pour l'évaluation de par exemple (typeof(f)) où
            // f donc n'a pas été transmise par le typeur (pcq le typeur donne que es spécialisations)
            // donc dans les fundefs de ILP2 il ne va pas la trouver et va déléguer à ILP 1
            return new TASTinteger("0", Type.PARAM);
        }
        return iast;
    }

    @Override
    public ITASTexpression visit(ITASTunaryOperation iast, Void data) throws ResolutionException {
        try {
            ITASTexpression operand = iast.getOperand().accept(this, data);
            String op = operatorEnvironment.getUnaryOperator(iast.getOperator());
            Type opt = operand.getType();

            ASToperator opresolved;
            if ("ILP_Opposite".equals(op)) {
                if (opt == Type.INT) opresolved = new ASToperator(op + SUFFIXE_INT);
                else if (opt == Type.FLOAT) opresolved = new ASToperator(op + SUFFIXE_FLOAT);
                else throw new ResolutionException("ILP_Opposite with bad type: " + opt);
                return new TASTunaryOperation(opresolved, operand, opt);
            } else if ("ILP_Not".equals(op)) {
                if (opt == Type.BOOL) opresolved = new ASToperator(op);
                else return
                    new TASTsequence(new ITASTexpression[]{operand, new TASTboolean("false", Type.BOOL)} ,Type.BOOL);

                return new TASTunaryOperation(opresolved, operand, opt);
            }
            throw new ResolutionException("operator " + op + " cannot be resolved");
        } catch (CompilationException e) {
            throw new ResolutionException(e);
        }
    }

    public ITASTexpression resolvePlus(ITASTexpression l, ITASTexpression r)
            throws ResolutionException {

        Type lt = l.getType();
        Type rt = r.getType();

        if (lt.equals(Type.STRING) || rt.equals(Type.STRING)) {

            TASTvariable fnVar = new TASTvariable(FCT_NAME_CONCAT, Type.STRING);
            return new TASTinvocation(fnVar, new ITASTexpression[]{castIfNeeded(l, Type.STRING),
                    castIfNeeded(r, Type.STRING)}, Type.STRING);

        } else if (Type.isNumeric(lt) && Type.isNumeric(rt)) {

            if (lt == Type.FLOAT || rt == Type.FLOAT) {
                return new TASTbinaryOperation(new ASToperator(OP_NAME_PLUS_FLOAT), castIfNeeded(l, Type.FLOAT),
                                                                                    castIfNeeded(r, Type.FLOAT) , Type.FLOAT);
            } else {
                return new TASTbinaryOperation(new ASToperator(OP_NAME_PLUS_INT), l, r, Type.INT);
            }
        } else {
            throw new ResolutionException("Not happening : Handled by typer");
        }
    }

    // Numeric arithmetic (- * / except plus special-cased)
    private ITASTexpression resolveNumeric(String op, ITASTexpression l, ITASTexpression r)
            throws ResolutionException {

        Type lt = l.getType();
        Type rt = r.getType();

        if (lt == Type.INT && rt == Type.INT) {
            return new TASTbinaryOperation(new ASToperator(op + SUFFIXE_INT), l, r, Type.INT);
        }else{
            return new TASTbinaryOperation(new ASToperator(op + SUFFIXE_FLOAT), castIfNeeded(l, Type.FLOAT),
                                                                                      castIfNeeded(r, Type.FLOAT),    Type.FLOAT);
        }

    }

    private ITASTexpression resolveEquality(String op, ITASTexpression l, ITASTexpression r)
            throws ResolutionException {
        // Slide du cours 4. 21/31
        Type lt = l.getType();
        Type rt = r.getType();

        if (lt.equals(rt)){
            // PAS besoin de cast
            return new TASTbinaryOperation(new ASToperator(op + "_" + lt), l, r, Type.BOOL);
        }else if (Type.isNumeric(l.getType()) && Type.isNumeric(r.getType())) {
            Type opType;
            try {
                opType = Type.unify(l.getType(), r.getType());
            } catch (TypingException e) {
                throw new ResolutionException(e);
            }

            return new TASTbinaryOperation(new ASToperator(op + "_" + opType), castIfNeeded(l, opType),
                                                                                    castIfNeeded(r, opType), Type.BOOL);
        }else{
            // Là les deux types sont différents et ne sont pas des numériques en mm temps

            String truth;
            if (op.equals("ILP_Equal"))
                truth = "false";
            else
                // Not equal
                truth = "true";

            return new TASTsequence( new ITASTexpression[]{l, r, new TASTboolean(truth, Type.BOOL)} ,Type.BOOL);

        }
    }


    // Comparisons (< <= > >=)
    private ITASTexpression resolveComparison(String op, ITASTexpression l, ITASTexpression r)
            throws ResolutionException {

        Type lt = l.getType();
        Type rt = r.getType();

        if(lt.equals(Type.STRING) && rt.equals(Type.STRING)){
            return new TASTbinaryOperation(new ASToperator(op + "_" + lt), l, r, Type.BOOL);
        }
        // Ici le typeur assure que les deux c'est des numériques
        if(lt.equals(Type.FLOAT) || rt.equals(Type.FLOAT)){
            return new TASTbinaryOperation(new ASToperator(op + SUFFIXE_FLOAT), castIfNeeded(l, Type.FLOAT),
                    castIfNeeded(r, Type.FLOAT), Type.BOOL);
        }
        // Les deux c'est des int
        return new TASTbinaryOperation(new ASToperator(op + SUFFIXE_INT), l, r, Type.BOOL);


    }

    // Logical operators: and / or / xor
    private ITASTexpression resolveBoolean(String op, ITASTexpression l, ITASTexpression r)
            throws ResolutionException {
        return binaryCast(op, l, Type.BOOL, r, Type.BOOL, Type.BOOL);
    }

    // modulo
    private ITASTexpression resolveModulo(ITASTexpression l, ITASTexpression r)
            throws ResolutionException {
        return binaryCast("ILP_Modulo", l, Type.INT, r, Type.INT, Type.INT);
    }

    @Override
    public ITASTexpression visit(ITASTbinaryOperation iast, Void data)
            throws ResolutionException {

        try {
            ITASTexpression l = iast.getLeftOperand().accept(this, data);
            ITASTexpression r = iast.getRightOperand().accept(this, data);
            String op = operatorEnvironment.getBinaryOperator(iast.getOperator());

            switch (op) {
                case "ILP_Plus":
                    return resolvePlus(l, r);

                case "ILP_Times":
                case "ILP_Minus":
                case "ILP_Divide":
                    return resolveNumeric(op, l, r);

                case "ILP_Equal":
                case "ILP_NotEqual":
                    return resolveEquality(op, l, r);

                case "ILP_GreaterThan":
                case "ILP_GreaterThanOrEqual":
                case "ILP_LessThan":
                case "ILP_LessThanOrEqual":
                    return resolveComparison(op, l, r);

                case "ILP_And":
                case "ILP_Or":
                case "ILP_Xor":
                    return resolveBoolean(op, l, r);

                case "ILP_Modulo":
                    return resolveModulo(l, r);

                default:
                    throw new ResolutionException(op + " operator cannot be resolved");
            }

        } catch (CompilationException e) {
            throw new ResolutionException(e);
        }
    }

    @Override
    public ITASTexpression visit(ITASTsequence iast, Void data) throws ResolutionException {
        ITASTexpression[] exprs = iast.getExpressions();
        if (exprs == null) return iast;
        List<ITASTexpression> out = new ArrayList<>(exprs.length);
        for (ITASTexpression e : exprs) {
            out.add(e.accept(this, data));
        }
        ITASTexpression[] arr = out.toArray(new ITASTexpression[0]);
        return new TASTsequence(arr, iast.getType());
    }

    @Override
    public ITASTexpression visit(ITASTalternative iast, Void data) throws ResolutionException {

        ITASTexpression cond =  castIfNeeded(iast.getCondition(), Type.BOOL);
        ITASTexpression consq =  iast.getConsequence().accept(this, data);
        if(iast.isTernary()){
            return new TASTalternative(cond, castIfNeeded(consq, iast.getType()),
                    castIfNeeded(iast.getAlternant().accept(this, data), iast.getType()), iast.getType());
        }else{
            // On complète avec une valeur par défaut
            ITASTexpression defau = null;
            switch (consq.getType()){
                case Type.INT -> defau = new TASTinteger("0", Type.INT);

                case Type.STRING -> defau = new TASTstring("", Type.STRING);

                case Type.FLOAT -> defau = new TASTfloat("0.0", Type.FLOAT);

                case Type.BOOL -> defau = new TASTboolean("false", Type.BOOL);
            }
            assert  defau != null;
            return new TASTalternative(cond, consq, defau, iast.getType());
        }

    }

    @Override
    public ITASTexpression visit(ITASTblock iast, Void data) throws ResolutionException {

        ITASTblock.ITASTbinding[] oldBindings = iast.getBindings();
        ITASTblock.ITASTbinding[] bindings = new ITASTblock.ITASTbinding[oldBindings.length];

        for (int i = 0; i<oldBindings.length; i++) {
            bindings[i] = new TASTblock.TASTbinding(oldBindings[i].getVariable(),
                    oldBindings[i].getInitialisation().accept(this, data)
            );
        }

        return new TASTblock(bindings, iast.getBody().accept(this, data), iast.getType());
    }

    private ITASTexpression resolveToString(ITASTexpression arg)
            throws ResolutionException {
        return castIfNeeded(arg, Type.STRING);
    }

    private ITASTexpression resolveTypeOf(ITASTexpression iast) throws ResolutionException {
        // RQ: iast est déja résolu rec
        return new TASTsequence(new ITASTexpression[]
                {iast, new TASTstring( iast.getType().toString(), Type.STRING)},
                Type.STRING);

    }

    private ITASTexpression resolvePrint(ITASTinvocation iast) throws ResolutionException {
        // Précondition que args.length == 1
        return new TASTinvocation(iast.getFunction(),
                new ITASTexpression[] {resolveToString(iast.getArguments()[0].accept(this, null))},
                Type.BOOL);
    }

    private ITASTexpression[] resolveArguments(ITASTinvocation iast, Void data)
            throws ResolutionException {
        ITASTexpression[] raw = iast.getArguments();
        ITASTexpression[] targs = new ITASTexpression[raw.length];
        for (int i = 0; i < raw.length; i++) {
            targs[i] = raw[i].accept(this, data);
        }
        return targs;
    }

    @Override
    public ITASTexpression visit(ITASTinvocation iast, Void data)
            throws ResolutionException {
        // function must be a variable
        ITASTexpression func = iast.getFunction();
        if (!(func instanceof ITASTvariable))
            throw new ResolutionException("Only named functions can be invoked");
        String fname = ((ITASTvariable) func).getName();
        ITASTexpression[] targs = resolveArguments(iast, data);

        // primitives handled specially
        if ("type_of".equals(fname)) return resolveTypeOf(targs[0]);
        if ("to_string".equals(fname)) return resolveToString(targs[0]);
        if ("print".equals(fname)) return resolvePrint(iast);
        throw new ResolutionException("function " + fname + " not a primitive");
    }
}
