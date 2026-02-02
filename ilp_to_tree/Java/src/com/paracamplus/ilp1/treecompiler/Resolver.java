package com.paracamplus.ilp1.treecompiler;

import com.paracamplus.ilp1.ast.ASToperator;
import com.paracamplus.ilp1.compiler.interfaces.*;
import com.paracamplus.ilp1.compiler.CompilationException;
import com.paracamplus.ilp1.treecompiler.interfaces.ITASTvisitor;
import com.paracamplus.ilp1.treecompiler.interfaces.*;
import com.paracamplus.ilp1.treecompiler.tast.*;

import java.util.ArrayList;
import java.util.List;

public class Resolver implements ITASTvisitor<ITASTexpression, Void, ResolutionException> {

  public static final String FCT_NAME_CONCAT = "concat";
  public static final String FCT_NAME_PLUS_INT = "LP_Plus_INT";
  public static final String FCT_NAME_PLUS_FLOAT = "LP_Plus_FLOAT";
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

  private TASTstring trueString = new TASTstring("true",Type.STRING);
  private TASTstring falseString = new TASTstring("false",Type.STRING);

  private ITASTexpression unaryInvocation(String name, ITASTexpression arg, Type retType) {
    TASTvariable fn = new TASTvariable(name, retType);
    ITASTexpression[] args = new ITASTexpression[]{ arg };
    return new TASTinvocation(fn, args, retType);
  }

  private ITASTexpression
    binaryCast(String name,
               ITASTexpression l, Type lt,
               ITASTexpression r, Type rt,
               Type returnType) {
    ITASTexpression lcast = castIfNeeded(l, lt);
    ITASTexpression rcast = castIfNeeded(r, rt);
    return new TASTbinaryOperation(new ASToperator(name),lcast,rcast,returnType);
  }

  /**
     Wraps a typed expression `expr` into an invocation that converts it to target type.
     If no conversion is needed (from == to), returns the original expr.
  */
  private ITASTexpression castIfNeeded(ITASTexpression expr, Type to) {
    Type from = expr.getType();
    if (from == to) return expr;

    String fnName = null;
    if (to == Type.STRING) {
      if (from == Type.INT) fnName = "string_of_int";
      else if (from == Type.FLOAT) fnName = "string_of_float";
      else if (from == Type.BOOL)
        return new TASTalternative(expr,trueString,falseString,Type.STRING);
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
      return new TASTsequence(arr,Type.BOOL);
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
    if (iast.getName().equals("pi")) return new TASTfloat("3.1415926535",Type.FLOAT);
    return iast;
  }

  @Override
  public ITASTexpression visit(ITASTunaryOperation iast, Void data) throws ResolutionException {
    try {
      ITASTexpression operand = iast.getOperand().accept(this, data);
      String op = operatorEnvironment.getUnaryOperator(iast.getOperator());
      Type opt = operand.getType();

      Type returnType;
      ASToperator opresolved;
      if ("ILP_Opposite".equals(op)){
        if (opt == Type.INT) opresolved = new ASToperator(op+"_INT");
        else if (opt == Type.FLOAT) opresolved = new ASToperator(op+"_FLOAT");
        else throw new ResolutionException("ILP_Opposite with bad type: "+opt);
        return new TASTunaryOperation(opresolved, operand,opt);
      } else if ("ILP_Not".equals(op)){
        if (opt == Type.BOOL) opresolved = new ASToperator(op);
        else return new TASTboolean("false", Type.BOOL);
        return new TASTunaryOperation(opresolved, operand,opt);
      }
      throw new ResolutionException("operator "+op+" cannot be resolved");
    } catch (CompilationException e) {
      throw new ResolutionException(e);
    }
  }

  public ITASTexpression resolvePlus(ITASTexpression l, ITASTexpression r)
    throws ResolutionException {
	   
       Type lt = l.getType();
       Type rt = r.getType();
       
       TASTvariable fnVar;
       if(lt.equals(Type.STRING) && rt.equals(Type.STRING)){
    	   
    	   fnVar = new TASTvariable(FCT_NAME_CONCAT, Type.FUNCTION);
    	   return new TASTinvocation(fnVar, new ITASTexpression[] {l,r}, Type.STRING);
    	   
       }else if (Type.isNumeric(lt) && Type.isNumeric(rt)) {
    	   
    	   if(lt == Type.FLOAT || rt == Type.FLOAT) {
    		   fnVar = new TASTvariable(FCT_NAME_PLUS_FLOAT, Type.FUNCTION);
        	   return new TASTinvocation(fnVar, new ITASTexpression[] {castIfNeeded(l, Type.FLOAT),castIfNeeded(r, Type.FLOAT)}, Type.FLOAT);
    	   }else {
    		   fnVar = new TASTvariable(FCT_NAME_PLUS_INT, Type.FUNCTION);
        	   return new TASTinvocation(fnVar, new ITASTexpression[] {l, r}, Type.FLOAT);
    	   }
       }else {
    	   throw new ResolutionException("Not happening ?");
       }
  }

  // Numeric arithmetic (+ - * / except plus special-cased)
  private ITASTexpression resolveNumeric(String op, ITASTexpression l, ITASTexpression r)
    throws ResolutionException {
       throw new ResolutionException("resolveNumeric not implemented yet");
  }

  private ITASTexpression resolveEquality(String op, ITASTexpression l, ITASTexpression r)
    throws ResolutionException {
       throw new ResolutionException("resolveEquality not implemented yet");
  }


  // Comparisons (< <= > >=)
  private ITASTexpression resolveComparison(String op, ITASTexpression l, ITASTexpression r)
    throws ResolutionException {
       throw new ResolutionException("resolveComparison not implemented yet");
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
       throw new ResolutionException("ITASTalternative not implemented yet");
  }

  @Override
  public ITASTexpression visit(ITASTblock iast, Void data) throws ResolutionException {
       throw new ResolutionException("ITASTblock not implemented yet");
  }

  private ITASTexpression resolveToString(ITASTexpression arg)
    throws ResolutionException {
       throw new ResolutionException("resolveToString not implemented yet");
  }

  private ITASTexpression resolveTypeOf(ITASTexpression iast) throws ResolutionException {
       throw new ResolutionException("resolveTypeOf not implemented yet");
  }

  private ITASTexpression resolvePrint(ITASTinvocation iast) throws ResolutionException {
       throw new ResolutionException("resolvePrint not implemented yet");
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
