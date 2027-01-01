# Pasting explicit Office-style task outlines

The normal Task Name paste in the first empty row examines an offered HTML selection before it uses plain text. Internal task rows still take precedence. Explicit Paste Values always uses available plain text; in that mode names in successive lines are intentionally separate, top-level tasks.

The current parser accepts one explicitly closed attribute-free list (ul or ol, with li children). It does not infer missing tags or styles. In the absence of a model that can represent a child with **no scheduled duration** as distinct from a milestone or a one-day estimate, normal paste refuses both understood and unsupported outlines. A refusal creates no tasks, changes no dates and adds no history. The message describes the separate, text-only alternative.

Ordinary table/TSV inputs, insert paste, internal task copying, populated projects, and resource sheets retain their existing paths. Rich-outline handling is not Office-wide formatting support. The Windows test supplies synthetic dual-format clipboard content; it is not a native Office or MSP compatibility result.
