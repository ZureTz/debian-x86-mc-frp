# 1 Hz lightweight maintenance: ensure trigger stays enabled (even after `/trigger stepup set 0`)
scoreboard players enable @a stepup
schedule function beijing_qol:heartbeat 20t replace
