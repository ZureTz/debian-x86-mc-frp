execute store success score @s stepup_state run attribute @s minecraft:step_height modifier value get beijing_qol:step_up 1
execute if score @s stepup_state matches 0 run attribute @s minecraft:step_height modifier add beijing_qol:step_up 0.45 add_value
tag @s add step_up_applied
