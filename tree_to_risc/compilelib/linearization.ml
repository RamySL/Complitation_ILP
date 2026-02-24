open Treelib
open Tree
open Tree_helper

exception LinearizationException of string

(* Utils *)

let wrap_w_location (a: 'a) (l: location): 'a located = 
  {payload = a; loc = l}

(* Rewrites the program by putting calls into explicit call by value *)
let normalize_call (temp_gen : typ -> string) (p : program) : program =
  (*TODO: add localisation handeling*)

  (* 
  Return the list moves that creates the temporaries for the call 
  (wraped in a seq .. seq end), and the transformed call expression with those tmps
  *)
  let handle_call (call: expr): stmt * expr = 
    let {payload = call_payload; loc = loc_ } = call in

    match call_payload with
      Call (fct, args, typ) -> 
        
      let moves, new_args = 
        List.fold_left (fun acc (t, arg) -> 
          let tmp_expr = wrap_w_location (Temp (temp_gen t)) loc_ in
          let move = wrap_w_location (Move (tmp_expr, arg)) loc_ in
          let new_arg = (t, tmp_expr) in

          (move::(fst acc), new_arg::(snd acc))
        ) 
        ([], []) args 
      in 
      (* TODO: Enhance the complexity (the use of list reversal)*)
      wrap_w_location (Seq (List.rev moves)) loc_,
      wrap_w_location (Call (fct, (List.rev new_args), typ)) loc_

      |_ -> failwith "Waiting for a Call expr"

  in

  let rec handle_expr (e: expr): expr = 
    let {payload = e_payload; loc = loc_ } = e in

    match e_payload with  
    | Binop  (op_, e1, e2) -> 
      wrap_w_location (Binop (op_, handle_expr e1, handle_expr e2)) loc_ 
    | Mem e -> 
      wrap_w_location (Mem (handle_expr e)) loc_
    | Call (fct, args, t) ->
      let moves, new_call = 
          let handeled_args = List.map (fun (t, arg) -> (t, handle_expr arg)) args in
          handle_call (wrap_w_location (Call (handle_expr fct, handeled_args, t)) loc_) 
      in
      (*
      Note: here the program is modified, we add the moves to create the tmps.
      We add: eseq seq [move] seq end call
      *)
      wrap_w_location (Eseq (moves, new_call)) loc_
    | Eseq (stm, e) -> 
      wrap_w_location (Eseq (handle_stmt stm, handle_expr e)) loc_
    (*Rest of cases are basic*)
    | _-> e 

  and handle_stmt (s:stmt): stmt = 
    let {payload = s_payload; loc = loc_ } = s in

    match s_payload with 
      | Move (e1, e2) -> 
        wrap_w_location (Move (handle_expr e1, handle_expr e2)) loc_
      | Sxp e ->
        wrap_w_location (Sxp (handle_expr e)) loc_
      | Jump (e1, labels) ->
        wrap_w_location (Jump (handle_expr e1, labels)) loc_
      | Cjump (rop, e1, e2, lbl1, lbl2) ->
        wrap_w_location (Cjump (rop, handle_expr e1, handle_expr e2, lbl1, lbl2)) loc_
      | Seq stmts ->
        wrap_w_location (Seq (List.map (fun s -> handle_stmt s) stmts)) loc_
      (*Rest of cases are basic*)
      | _ -> s
  in
  
  List.map (fun s -> handle_stmt s) p

(* Rewrites the program by linearizing it. At the end, no seq or eseq must remain *)
let linearize (temp_gen : typ -> string) (p : program) : program =
  raise (LinearizationException "linearize not implemented yet")

(* CJUMP normalization: ensures that every CJUMP is immediately followed by its
   false label. *)
let rec normalize_cjump (label_gen : unit -> string) (p : program) : program =
  raise (LinearizationException "normalize_cjump not implemented yet")

(** This function performs the transformation to LIR and generate the .lir file.
    operation made are:
    - call by value transformation
    - flattening  the sequences and eseq lift until a fixpoint is reached
    - It calls basic block reordering
    - naive CJump normalization (label insertion if needed) *)
let linearize (p : program) (filename : string) : program =
  let oc = open_out "sortie.txt" in
  let fmt = Format.formatter_of_out_channel oc in
  

  let temp_gen = fresh_temp p in
  let label_gen = fresh_label p in
  let normalized_calls = normalize_call temp_gen p in

  Format.fprintf fmt "%a%!" print_prog normalized_calls;

  let linearized = linearize temp_gen normalized_calls in
  let reordered = Blocks.reordering linearized in
  let normalized_cjump = normalize_cjump label_gen reordered in
  let oc = open_out filename in
  let fmt = Format.formatter_of_out_channel oc in
  Format.fprintf fmt "%a%!" print_prog normalized_cjump;
  normalized_cjump
