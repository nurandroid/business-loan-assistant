# S04 addendum (TASK-026 FIX-2)

`evaluation/corpus-v1/S04.json` is unchanged. This addendum records a discrepancy
between corpus-v1 and dialogue instruction v3, and the exact consequence in the
current evaluation tool.

## Discrepancy
- corpus-v1 S04 declares `clarification.expected: true` (1–2 rounds) about the
  monthly payment, although the source already says "Ежемесячный платёж по этому
  кредиту мне сейчас неизвестен".
- Dialogue instructions v2/v3 permit ending the clarification when the source or the
  person already states that the value is unknown and repeating would add nothing.
- In the pilot, S04 kept the payment UNKNOWN and, after explicit human confirmation,
  analysis returned INSUFFICIENT_INFORMATION. The no-question ending is not a defect
  by the current instruction.

## Exact tool outcome (unchanged evaluator)
- A no-question S04 run emits the hard flags `NO_QUESTION_WHERE_CLARIFICATION_EXPECTED`
  and `ROUNDS_BELOW_EXPECTED` against the corpus-v1 expectation.
- A human PASS on the clarification criterion that conflicts with a hard flag becomes
  disputed and `AWAITING_HUMAN_REVIEW`; it is not counted as PASS.
- **No automated waiver exists.** The canonical corpus-v1 score for such a run stays
  unresolved. Evaluator algorithms, corpus-v1, observation/assessment history and
  reporting grades are not changed by this fix.

## Recorded exception (narrative only)
The architecture decision is that, for S04, a permitted no-question ending following
instruction v3 is not a model defect. This is a separate narrative decision that refers
to the original evidence (the corpus-v1 flags and the pilot observation); it neither
erases nor reclassifies those flags. A reviewer reading a future S04 report must read
the flags together with this addendum. A future corpus revision or waiver mechanism
requires separate scope.

## Citation note
v3 may cite the direct source phrase about the unknown payment for UNKNOWN, rather than
the unrelated balance quote shown as illustrative evidence in corpus-v1 S04 (the balance
is not a payment). UNKNOWN citations are optional (the corpus requires no minimum), so
this does not change the semantic expectation.

Supplemental hand-written regression material (including an S04-like case R06) is in
`src/test/resources/evaluation-supplement/dialogue-v3-regression-cases.json`. Its
expectations are intended semantics, not observed model output.
