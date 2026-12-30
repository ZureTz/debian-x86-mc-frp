tag @s remove step_up_toggled
execute unless entity @s[tag=step_up_enabled] run function beijing_qol:enable
execute unless entity @s[tag=step_up_toggled] if entity @s[tag=step_up_enabled] run function beijing_qol:disable
tag @s remove step_up_toggled
scoreboard players set @s stepup 0
scoreboard players enable @s stepup
