-- One database per service, all owned by the application user.
CREATE DATABASE orders OWNER inbox;
CREATE DATABASE loyalty OWNER inbox;
CREATE DATABASE loyalty_vt OWNER inbox;
CREATE DATABASE notifications OWNER inbox;
