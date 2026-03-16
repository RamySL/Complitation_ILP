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

(*
--- Le but c'est d'avoir à la fin un seq .. seq end avec aucun seq imbriqué et aucun eseq à l'interieur

Rules to apply:
  - 1) Seq flattening: nested seqs can be removed and all stmts regrouped in the root seq (done)
  - 2) For nested eseqs we can replace the eseqs of higher depth with one seq that regroup 
  all of their stmt and keep one eseq at root (done)
  - 3) One eseq can be replace by seq by wraping the expr in sxp (not yet)
  - 4) by 2 and 3. we can see the necessety to have only one eseq at the root so we can replace it. 
  Therefor we can use a rool of moving eseq towards the root (as in binop example) (done)
  - 5) sxp eseq s e -> seq s sxp e (done)

Faire attention aux changement d'ordre entre expr et stmt à cause des effets de bords, vérifier que ça commute,
si ça ne commute pas on est obligé de faire une nouvelle tmp pour faire une copie et ne pas etre affecter par 
l'effet de bord 

*)

let linearize (temp_gen : typ -> string) (p : program) : program =

    (*
    Auxil function to handle the Binop node when there will be risk of side effect
    
    let aux_Binop () = () in

    *)

    (*
    root_eseq: c'est pour savoir si on est sur un noeud Eseq, si c'est la racine dans le cas ou on a 
    des eseq imbriqué, comme ça on garde que la racine et on dégage les autres
    *)
    let rec handle_expr (e: expr): expr = 
      let {payload = e_payload; loc = loc_ } = e in

      match e_payload with  

      | Binop  (op_, e1, e2) -> 
        (* Commutation avec e2 !*)
        (* TODO: Factorise*)
        let {payload = rec_payload1; loc = loc_ } as rec_expr1 = handle_expr e1 in
        let {payload = rec_payload2; loc = loc_ } as rec_expr2 = handle_expr e2 in
        let t_op = if is_float op_ then Float else Int in
        (
        match rec_payload1, rec_payload2 with

          | Eseq (stm1, e1), Eseq (stm2, e2)  ->
              let tmp_expr = wrap_w_location (Temp (temp_gen t_op)) loc_ in
              let move_tmp = wrap_w_location (Move (tmp_expr, e1)) loc_ in
              let seq_stm = wrap_w_location (Seq [stm1; move_tmp; stm2]) loc_ in
              let binop_expr = wrap_w_location (Binop (op_, tmp_expr, e2)) loc_ in

              wrap_w_location (Eseq (seq_stm, binop_expr)) loc_

          | Eseq (stm1, e1), _ ->
              let binop_expr = wrap_w_location (Binop (op_, e1, rec_expr2)) loc_ in
              wrap_w_location (Eseq (stm1, binop_expr)) loc_

          | _, Eseq (stm2, e2) ->
              let tmp_expr = wrap_w_location (Temp (temp_gen t_op)) loc_ in
              let move_tmp = wrap_w_location (Move (tmp_expr, e2)) loc_ in
              let seq_stm = wrap_w_location (Seq [move_tmp; stm2]) loc_ in
              let binop_expr = wrap_w_location (Binop (op_, rec_expr1, tmp_expr)) loc_ in
              wrap_w_location (Eseq (seq_stm, binop_expr)) loc_

          | _, _ -> wrap_w_location (Binop(op_, rec_expr1, rec_expr2)) loc_    
        )
      | Mem e -> 
        wrap_w_location (Mem (handle_expr e)) loc_

      | Call _ ->
        (*Note: the normalize call phase transform the call to become basic for this case*)
        e

      | Eseq (stm, e) -> 
        (* If nested Eseqs, replace all but the root with an seq seqend
        !! Avec cette version on a du coup à la place des imbrication de Seq *)
        let {payload = rec_payload'; loc = loc_ } as rec_expr' = handle_expr e in
        let rec_instr = handle_stmt stm in
        (
        match rec_payload' with
          |Eseq (stm', e') ->
            let seq = wrap_w_location (Seq [rec_instr; stm']) loc_ in
            wrap_w_location (Eseq (seq, e')) loc_ 
          |_ -> 
            wrap_w_location (Eseq (rec_instr, rec_expr')) loc_ 
        )
      (*Rest of cases are basic*)
      | _-> e 

  and handle_stmt (s:stmt): stmt = 
    let {payload = s_payload; loc = loc_ } = s in

    match s_payload with 
      | Move (e1, e2) -> 
        wrap_w_location (Move (handle_expr e1, handle_expr e2)) loc_
      | Sxp e ->
        (* sxp eseq s e -> seq s sxp e *)
        let {payload = rec_payload'; loc = loc_ } as rec_e  = handle_expr e in
        (
          let sxp = wrap_w_location (Sxp (rec_e)) loc_ in
          match rec_payload' with 
            |Eseq (s, e) -> wrap_w_location (Seq([s; sxp])) loc_ 
            |_ -> sxp
        )
      | Jump (e1, labels) ->
        wrap_w_location (Jump (handle_expr e1, labels)) loc_
      | Cjump (rop, e1, e2, lbl1, lbl2) ->
        wrap_w_location (Cjump (rop, handle_expr e1, handle_expr e2, lbl1, lbl2)) loc_
      | Seq stmts ->
        (* Flattening *)
        let new_stmt_list = 
          List.fold_right (fun s acc -> 
           
            let {payload = rec_payload'; loc = loc_ } as rec_s  = handle_stmt s in
            (
            match rec_payload' with 
              |Seq stmts' -> stmts'@acc
              |_ -> rec_s::acc
            )
          
          ) stmts [] in

        wrap_w_location (Seq (new_stmt_list)) loc_
      (*Rest of cases are basic*)
      | _ -> s
  in

  (* Loop until fix_point become true*)
  let rec loop (p: program) (fix_point: bool): program =
    if fix_point then
      (* Il reste une passe pour enlever les Seq sur la surface (qui ne contiennent plus déja de seq)*) 
       List.fold_right (fun s acc -> 
           
            let {payload = rec_payload'; loc = loc_ } = s in
            (
            match rec_payload' with 
              |Seq stmts -> stmts@acc
              |_ -> s::acc
            )
          
          ) p [] 
      
    else 
      (*Traitement*)
      let new_p = List.fold_right (fun s acc  -> (handle_stmt s) :: acc) p [] in
      loop new_p true (*(new_p = p)*)

  in

  loop p false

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
  (*let oc = open_out "sortie.txt" in
  let fmt = Format.formatter_of_out_channel oc in*)
  
  let temp_gen = fresh_temp p in
  let label_gen = fresh_label p in
  let normalized_calls = normalize_call temp_gen p in

  (*Format.fprintf fmt "%a%!" print_prog normalized_calls;*)

  let linearized = linearize temp_gen normalized_calls in
  let reordered = Blocks.reordering linearized in
  let normalized_cjump = normalize_cjump label_gen reordered in
  let oc = open_out filename in
  let fmt = Format.formatter_of_out_channel oc in
  Format.fprintf fmt "%a%!" print_prog normalized_cjump;
  normalized_cjump
