package com.paracamplus.ilp2.treecompiler;

import java.util.*;

import com.paracamplus.ilp1.compiler.interfaces.IOperatorEnvironment;
import com.paracamplus.ilp1.compiler.interfaces.IGlobalVariableEnvironment;
import com.paracamplus.ilp1.interfaces.IASTexpression;
import com.paracamplus.ilp1.interfaces.IASTinvocation;
import com.paracamplus.ilp1.interfaces.IASTvariable;
import com.paracamplus.ilp1.treecompiler.tast.TASTstring;
import com.paracamplus.ilp2.interfaces.IASTprogram;
import com.paracamplus.ilp2.interfaces.IASTassignment;
import com.paracamplus.ilp2.interfaces.IASTloop;
import com.paracamplus.ilp2.interfaces.IASTfunctionDefinition;
import com.paracamplus.ilp2.interfaces.IASTvisitor;
import com.paracamplus.ilp1.treecompiler.interfaces.*;
import com.paracamplus.ilp1.treecompiler.tast.Type;
import com.paracamplus.ilp1.treecompiler.tast.TASTvariable;
import com.paracamplus.ilp1.treecompiler.tast.TASTinvocation;
import com.paracamplus.ilp1.treecompiler.TypingException;
import com.paracamplus.ilp2.treecompiler.tast.*;
import com.paracamplus.ilp2.treecompiler.interfaces.*;


public class Typer extends com.paracamplus.ilp1.treecompiler.Typer
  implements IASTvisitor<ITASTexpression, Void, TypingException> {

  public Typer(IOperatorEnvironment ioe, IGlobalVariableEnvironment igve) {
    super(ioe,igve);
  }

  public TASTprogram visit(IASTprogram iast) throws TypingException {
      TASTprogram p = visit(iast,null);
      return p;
  }

  final class FunctionKey {
	// not Mangled name
    final String name;
    final List<Type> argTypes;

    FunctionKey(String name,  List<Type> argTypes){
      this.name = name;
      this.argTypes=argTypes;
    }

    @Override
    public boolean equals(Object o) {
      if (!(o instanceof FunctionKey)) return false;
      FunctionKey k = (FunctionKey) o;
      return name.equals(k.name) && argTypes.equals(k.argTypes);
    }

    @Override
    public int hashCode() {
      return Objects.hash(name, argTypes);
    }

    @Override
    public String toString() {
      StringBuilder sb = new StringBuilder();
      sb.append(name).append("(");
      for (int i = 0; i < argTypes.size(); i++) {
        sb.append(argTypes.get(i));
        if (i < argTypes.size() - 1) sb.append(", ");
      }
      sb.append(")");
      return sb.toString();
    }
  }

  // function defintions are stored as is and will be typed upon invocation
  private final Map<String, IASTfunctionDefinition> functions = new HashMap<>();
  protected Map<FunctionKey, ITASTfunctionDefinition> specializations = new HashMap<>();
  protected Map<FunctionKey, Type> specializedReturnTypes = new HashMap<>();

  //TODO: mangle n'est jms utilisé (est-ce normal ?) ça n'a pas l'air d'être le cas
  public void printDebugInfo() {
    System.out.println("=== Functions ===");
    for (Map.Entry<String, IASTfunctionDefinition> entry : functions.entrySet()) {
      String name = entry.getKey();
      IASTfunctionDefinition fdef = entry.getValue();
      System.out.println("Function: " + name + ", params: " +
                         Arrays.toString(fdef.getVariables()));
    }

    System.out.println("\n=== Specializations ===");
    for (Map.Entry<FunctionKey, ITASTfunctionDefinition> entry : specializations.entrySet()) {
      FunctionKey key = entry.getKey();
      ITASTfunctionDefinition spec = entry.getValue();
      System.out.println("Specialization: " + key.name + key.argTypes +
                         " -> mangled: " + spec.getName());
    }

    System.out.println("\n=== Specialized Return Types ===");
    for (Map.Entry<FunctionKey, Type> entry : specializedReturnTypes.entrySet()) {
      FunctionKey key = entry.getKey();
      Type retType = entry.getValue();
      System.out.println("Return type for " + key.name + key.argTypes + " -> " + retType);
    }
  }


  private String mangle(String name, Type[] types) {
    StringBuilder sb = new StringBuilder(name);
    for (Type t : types) {
      sb.append("__").append(t.name().toLowerCase());
    }
    return sb.toString();
  }

  public TASTprogram visit(IASTprogram iast, Void context) throws TypingException {

      IASTfunctionDefinition[] fundefs = iast.getFunctionDefinitions();
      ITASTfunctionDefinition[] tFundefs = new ITASTfunctionDefinition[fundefs.length];

      for (int i = 0; i < fundefs.length ; i++) {
          visit(fundefs[i], context);
          //Fix: correct de rajouter dans defs les définitions avant spécialisation ?
          // Nécessaire pour par ex typeof () et donc la réponse attendu serait PARAM. u80-1.hir
          tFundefs[i] =
              new TASTfunctionDefinition(new TASTvariable(fundefs[i].getName(), Type.FUNCTION),
                      Arrays.stream(fundefs[i].getVariables()).map(v -> new TASTvariable(v.getName(), Type.PARAM))
                              .toArray(ITASTvariable[]::new),
                      new TASTstring("VOID", Type.STRING),
                      Type.PARAM
              );
      }

      ITASTexpression body = iast.getBody().accept(this, context);
    Collection<ITASTfunctionDefinition> defs = specializations.values();

    ArrayList<ITASTfunctionDefinition> defsL = new ArrayList<>(defs);
    defsL.addAll(Arrays.asList(tFundefs));

    ITASTfunctionDefinition[] defArray = defsL.toArray(new ITASTfunctionDefinition[0]);
    return new TASTprogram(defArray,body,body.getType());
  }

  // function defintions are stored as is and will be typed upon invocation
  public void visit(IASTfunctionDefinition iast, Void context)
    throws TypingException {
    functions.put(iast.getName(), iast);
    functionTypes.put(iast.getName(),Type.PARAM);
  }


  /**
   * Type-check and specialize the body of a function for a given specialization key.
   *
   * This method is called once a function signature (name + argument types)
   * has already been selected. Its role is to:
   *
   *  1) Create a new local scope for the function body
   *  2) Bind each formal parameter to a typed variable
   *  3) Type-check the function body in this environment
   *  4) Record the resulting return type
   *  5) Build the specialized function definition
   *
   * Important:
   * - This method must NOT try to infer argument types.
   *   They are already provided by the FunctionKey.
   * - The function body may contain calls to other functions,
   *   including recursive or mutually recursive ones.
   */
  private void typeFunctionBody(IASTfunctionDefinition fdef, FunctionKey key)
    throws TypingException {
	  
	  this.specializedReturnTypes.put(key, Type.PARAM);
	  this.enterScope();
	  
	  List<Type> argsT = key.argTypes;
	  IASTvariable[] vars = fdef.getVariables();
	  ITASTvariable[] varsT = new ITASTvariable[vars.length];
	  assert(argsT.size() == vars.length);
	  
	  for(int i = 0; i<vars.length; i++) {
		  ITASTvariable vt = new TASTvariable(vars[i].getName(), argsT.get(i));
		  this.bindVariableAs(vt.getName(), vt);
		  varsT[i] = vt;
	  }
      ITASTexpression bodyEt = fdef.getBody().accept(this, null);

      this.specializedReturnTypes.put(key, Type.unify(bodyEt.getType(), Type.PARAM));

      // Fix: on utilise bien mancgle ici
	  ITASTfunctionDefinition fdefT = 
			  new TASTfunctionDefinition(new TASTvariable(mangle(fdef.getName(), argsT.toArray(new Type[0])), Type.FUNCTION),
                      varsT, bodyEt, bodyEt.getType());

	  this.specializations.put(key, fdefT);

      this.leaveScope();
	  
  }

  @Override
  public ITASTexpression visit(IASTinvocation iast, Void context)
    throws TypingException {
    // function must be a variable
    IASTexpression f = iast.getFunction();
    if (!(f instanceof IASTvariable))
      typeError("Only named functions can be invoked");
    String fname = ((IASTvariable) f).getName();
    IASTfunctionDefinition fdef = functions.get(fname);
    // primitive
    if (fdef == null) return super.visit(iast,context);
    else {

  	  	IASTexpression [] args = iast.getArguments();
  	  	ITASTexpression[] argsEt = new ITASTexpression[args.length];
  	  	List<Type> argsT = new ArrayList <Type> ();

	  	for (int i = 0; i<args.length; i++) {
	  		argsEt[i] = args[i].accept(this, context);
	  		argsT.add(argsEt[i].getType());
	  	 }

	  	FunctionKey key = new FunctionKey(fname, argsT);
	  	Type retType = this.specializedReturnTypes.get(key);
	  	
	  	if(retType == null) {
	  		// Première fois qu'on appel la fct
	  		// le type body fait un effet de bord sur specializedReturnTypes
	  		this.typeFunctionBody(fdef, key);
	  	}

        // Fix: On utilise bien mangle ici ? parceque les fundefs pour le resolver on lui donne des mangles
        // Donc pour que les invocations ait du sens ?

        //FIXME: on peut avoir retType mais pas etre présent dans specialisations
        return new TASTinvocation(
                    new TASTvariable(mangle(fdef.getName(), argsT.toArray(new Type[0])), retType)
                  , argsEt, this.specializedReturnTypes.get(key));
    }

  }

  @Override
  public ITASTexpression visit(IASTloop iast, Void context) throws TypingException {
   
	  return new TASTloop(iast.getCondition().accept(this, context), 
			  iast.getBody().accept(this, context),
			  Type.BOOL);
  }
  /**
   * ! Important, les variables globales vont être misent dans le premier élément de la stack 
   * qui lui n'a pas été créer par un block bind donc il ne risque pas d'être pop
   */
  @Override
  public ITASTexpression visit(IASTassignment iast, Void context) throws TypingException {
	  
	  ITASTexpression et = iast.getExpression().accept(this, context);
      IASTvariable v = iast.getVariable();
      ITASTvariable vtlookup = this.lookupVariable(v.getName());
      ITASTvariable vt = new TASTvariable(v.getName(), et.getType());
      
      if (vtlookup == null) {
        // Là on doit déclarer une nouvelle variable global dans le tous premier Map 
    	  // qui a été push
    	this.envStack.getLast().put(v.getName(), vt);
      }else {
    	  // La variable existe, il faut la modifier
	    for (Map<String,ITASTvariable> scope : envStack) {
	        if (scope.containsKey(vt.getName())){
                scope.put(vt.getName(), vt);
                break;
            }
        }
      }
	  return new TASTassignment(vt, et, et.getType());
  }
}
