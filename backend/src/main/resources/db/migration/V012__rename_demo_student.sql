-- The demo student account is renamed. New databases get the name from the seed; this updates databases created earlier.
UPDATE users SET display_name = 'Manasa Manogna' WHERE email = 'student@demo.neetiitpro.local';
