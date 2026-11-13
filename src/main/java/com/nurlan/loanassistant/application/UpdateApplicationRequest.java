package com.nurlan.loanassistant.application;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.math.BigInteger;

@JsonDeserialize(using = UpdateApplicationRequestDeserializer.class)
public record UpdateApplicationRequest(CreateApplicationRequest fields, BigInteger expectedDataVersion) {}
