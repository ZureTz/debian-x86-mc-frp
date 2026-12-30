# Remove modifier immediately while sneaking (prevents stepping off/up unintended edges while crouching)
execute if entity @s[tag=step_up_applied] if predicate beijing_qol:is_sneaking run function beijing_qol:remove_modifier

# Apply modifier immediately when not sneaking
execute unless entity @s[tag=step_up_applied] unless predicate beijing_qol:is_sneaking run function beijing_qol:apply_modifier

# Self-heal on tick 1 after death/respawn (tags persist across death while AttributeMap resets)
execute if entity @s[tag=step_up_applied] unless predicate beijing_qol:is_sneaking store success score @s stepup_state run attribute @s minecraft:step_height modifier value get beijing_qol:step_up 1
execute if entity @s[tag=step_up_applied] unless predicate beijing_qol:is_sneaking if score @s stepup_state matches 0 run function beijing_qol:apply_modifier
