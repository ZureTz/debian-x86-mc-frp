# Beijing QoL: Smooth 1-block step-up initialization
scoreboard objectives add stepup trigger
scoreboard objectives add stepup_state dummy
scoreboard players enable @a stepup
schedule function beijing_qol:heartbeat 20t replace
