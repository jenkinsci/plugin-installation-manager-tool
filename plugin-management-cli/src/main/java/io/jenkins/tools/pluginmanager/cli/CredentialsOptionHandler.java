package io.jenkins.tools.pluginmanager.cli;

import io.jenkins.tools.pluginmanager.config.Credentials;
import org.apache.commons.lang3.StringUtils;
import org.kohsuke.args4j.CmdLineException;
import org.kohsuke.args4j.CmdLineParser;
import org.kohsuke.args4j.OptionDef;
import org.kohsuke.args4j.spi.OneArgumentOptionHandler;
import org.kohsuke.args4j.spi.Setter;

public class CredentialsOptionHandler extends OneArgumentOptionHandler<Credentials> {

    public CredentialsOptionHandler(CmdLineParser parser, OptionDef option, Setter<? super Credentials> setter) {
        super(parser, option, setter);
    }

    @Override
    protected Credentials parse(String argument) throws CmdLineException {
        // extract the 4 pieces: username, password, host, port
        final String[] withPort = argument.split(":", 4);
        // the port is optional: without a number (or -1, any port) in its place, any further ':' is part of the password
        if (withPort.length == 4 && (StringUtils.isNumeric(withPort[1]) || "-1".equals(withPort[1]))) {
            return new Credentials(withPort[2], withPort[3], withPort[0], Integer.parseInt(withPort[1]));
        }
        final String[] parts = argument.split(":", 3);
        if (parts.length < 3) {
            throw new CmdLineException(owner, Messages.INVALID_CREDENTIALS_VALUE, argument);
        }
        return new Credentials(parts[1], parts[2], parts[0]);
    }

    @Override
    public String getDefaultMetaVariable() {
        return "CREDENTIALS";
    }
}
